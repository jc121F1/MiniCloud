#!/usr/bin/env python3
"""Read-only checks for MiniCloud Markdown task cards.

Run from anywhere with ``python scripts/check_board.py``. The checker reads cards
and Git metadata; it never edits cards, branches, or worktrees. It accepts the
flat frontmatter and inline lists used by the task template, without a YAML
package dependency.
"""

from __future__ import annotations

import argparse
import fnmatch
import re
import subprocess
import sys
from dataclasses import dataclass
from datetime import date
from pathlib import Path
from urllib.parse import unquote


ROOT = Path(__file__).resolve().parents[1]
TASKS = ROOT / "docs" / "tasks"
STATUSES = {"backlog", "approved", "in_progress", "review", "blocked", "done"}
ACTIVE_STATUSES = {"in_progress", "review", "blocked"}
UNASSIGNED = {"", "unassigned"}
MISSING = {"", "unassigned", "pending"}
LINK = re.compile(r"(?<!!)\[[^\]]+\]\(([^)]+)\)")
DATE_PREFIX = re.compile(r"^(\d{4}-\d{2}-\d{2})(?:\s|$)")
ID_FORMAT = re.compile(r"MC-\d{3,}$")
GLOB = re.compile(r"[*?\[]")
COORDINATOR_PATHS = (
    "build.gradle.kts", "settings.gradle.kts", "gradle.properties",
    "gradlew", "gradlew.bat", "gradle/**", "config/**", ".github/**",
    "docs/**", "AGENTS.md", "CLAUDE.md", "README.md", "scripts/**",
    "src/main/java/jc121f1/dagger/**", "src/main/java/jc121f1/runtime/**",
    "src/main/java/jc121f1/Main.java",
)


@dataclass
class Card:
    path: Path
    fields: dict[str, str | list[str]]
    body: str

    @property
    def id(self) -> str:
        return str(self.fields.get("id", ""))

    @property
    def status(self) -> str:
        return str(self.fields.get("status", ""))

    def scalar(self, key: str) -> str:
        value = self.fields.get(key, "")
        return value if isinstance(value, str) else ""

    def items(self, key: str) -> list[str]:
        value = self.fields.get(key, [])
        return value if isinstance(value, list) else []


class Report:
    def __init__(self) -> None:
        self.errors: list[str] = []
        self.warnings: list[str] = []

    def error(self, card: Card | Path, message: str) -> None:
        label = (card.id or card.path.name) if isinstance(card, Card) else card.name
        self.errors.append(f"{label}: {message}")

    def warn(self, card: Card, message: str) -> None:
        self.warnings.append(f"{card.id or card.path.name}: {message}")


def parse_value(raw: str) -> str | list[str]:
    raw = raw.strip()
    if raw.startswith("[") and raw.endswith("]"):
        contents = raw[1:-1].strip()
        return [part.strip().strip("\"'") for part in contents.split(",")] if contents else []
    if raw.startswith(('"', "'")) and raw.endswith(raw[0]):
        return raw[1:-1]
    return raw


def read_card(path: Path, report: Report) -> Card | None:
    text = path.read_text(encoding="utf-8-sig")
    lines = text.splitlines()
    if not lines or lines[0].strip() != "---":
        report.error(path, "missing YAML frontmatter")
        return None
    try:
        end = next(i for i in range(1, len(lines)) if lines[i].strip() == "---")
    except StopIteration:
        report.error(path, "frontmatter has no closing ---")
        return None
    fields: dict[str, str | list[str]] = {}
    for number, line in enumerate(lines[1:end], 2):
        if not line.strip() or line.lstrip().startswith("#"):
            continue
        if line.startswith((" ", "\t")) or ":" not in line:
            report.error(path, f"frontmatter line {number} is not a flat key: value")
            continue
        key, raw = line.split(":", 1)
        key = key.strip()
        if key in fields:
            report.error(path, f"duplicate frontmatter field {key}")
        fields[key] = parse_value(raw)
    card = Card(path, fields, "\n".join(lines[end + 1 :]))
    for key in ("depends_on", "files"):
        if key in fields and not isinstance(fields[key], list):
            report.error(card, f"{key} must be an inline list, such as [] or [MC-001]")
    return card


def dated(value: str) -> bool:
    match = DATE_PREFIX.match(value)
    if not match or len(value.strip()) <= 10:
        return False
    try:
        date.fromisoformat(match.group(1))
    except ValueError:
        return False
    return True


def git(*args: str) -> bool:
    result = subprocess.run(
        ["git", "-c", f"safe.directory={ROOT.as_posix()}", *args],
        cwd=ROOT,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
        check=False,
    )
    return result.returncode == 0


def registered_worktrees() -> set[Path]:
    result = subprocess.run(
        ["git", "-c", f"safe.directory={ROOT.as_posix()}", "worktree", "list", "--porcelain"],
        cwd=ROOT,
        capture_output=True,
        text=True,
        check=False,
    )
    if result.returncode != 0:
        return set()
    return {
        Path(line.removeprefix("worktree ")).resolve()
        for line in result.stdout.splitlines()
        if line.startswith("worktree ")
    }


def clean_scope(scope: str) -> str | None:
    scope = scope.replace("\\", "/").strip().rstrip("/")
    if not scope or scope.startswith("/") or re.match(r"^[A-Za-z]:", scope):
        return None
    if any(part in {"", ".", ".."} for part in scope.split("/")):
        return None
    return scope


def intersects(first: str, second: str) -> bool:
    """Conservative intersection check; complex glob pairs may be reported."""
    if first == second:
        return True
    if first.endswith("/**"):
        prefix = first[:-3]
        if second == prefix or second.startswith(prefix + "/"):
            return True
    if second.endswith("/**"):
        prefix = second[:-3]
        if first == prefix or first.startswith(prefix + "/"):
            return True
    first_glob = GLOB.search(first)
    second_glob = GLOB.search(second)
    if not first_glob and not second_glob:
        return False
    if not first_glob:
        return fnmatch.fnmatchcase(first, second)
    if not second_glob:
        return fnmatch.fnmatchcase(second, first)
    first_prefix = first[: first_glob.start()]
    second_prefix = second[: second_glob.start()]
    return first_prefix.startswith(second_prefix) or second_prefix.startswith(first_prefix)


def check_links(card: Card, report: Report) -> None:
    for match in LINK.finditer(card.body):
        target = match.group(1).strip().split()[0].strip("<>")
        target = unquote(target.split("#", 1)[0])
        if not target or re.match(r"^[a-z][a-z0-9+.-]*:", target, re.I):
            continue
        if not (card.path.parent / target).exists():
            report.error(card, f"broken local link: {target}")


def check_fields(card: Card, report: Report, worktrees: set[Path]) -> None:
    if card.scalar("type") != "task":
        report.error(card, "type must be task")
    if not ID_FORMAT.fullmatch(card.id):
        report.error(card, "id must look like MC-001")
    if not card.path.name.startswith(card.id + "-"):
        report.error(card, "filename must start with the card ID and a hyphen")
    if card.status not in STATUSES:
        report.error(card, f"invalid status {card.status!r}")
    check_links(card, report)

    approved = card.status in {"approved", "in_progress", "review", "done"}
    assigned = card.status in {"in_progress", "review"} or (
        card.status == "blocked" and card.scalar("assigned_to") not in UNASSIGNED
    )
    if approved or assigned:
        if not dated(card.scalar("approval_record")):
            report.error(card, "approval_record needs a date and description of approved scope")
    if card.status == "blocked":
        for field in ("blocker", "blocker_owner", "next_action"):
            if card.scalar(field).lower() in MISSING:
                report.error(card, f"blocked card needs {field}")

    if assigned:
        for field in ("assigned_to", "ecosystem"):
            if card.scalar(field).lower() in MISSING:
                report.error(card, f"active assignment needs {field}")
        editing = bool(card.items("files"))
        for field in ("branch", "base_commit", "worktree"):
            value = card.scalar(field)
            if editing and value.lower() in MISSING | {"not_required"}:
                report.error(card, f"editing assignment needs {field}")
            if not editing and value != "not_required":
                report.error(card, f"non-editing assignment must set {field}: not_required")
        if editing:
            branch = card.scalar("branch")
            base = card.scalar("base_commit")
            worktree = card.scalar("worktree")
            if branch and not git("show-ref", "--verify", "--quiet", f"refs/heads/{branch}"):
                report.error(card, f"local branch does not exist: {branch}")
            if base and not git("cat-file", "-e", f"{base}^{{commit}}"):
                report.error(card, f"base_commit is not a local commit: {base}")
            if worktree and worktree.lower() not in MISSING | {"not_required"}:
                path = Path(worktree)
                if not path.is_absolute():
                    report.error(card, f"worktree must be an absolute path: {worktree}")
                elif not path.is_dir():
                    report.error(card, f"worktree directory does not exist: {worktree}")
                elif path.resolve() not in worktrees:
                    report.error(card, f"directory is not a registered Git worktree: {worktree}")

    if card.status in {"review", "done"}:
        editing = bool(card.items("files"))
        handoff = card.scalar("handoff_commit")
        if editing and handoff.lower() in MISSING | {"not_required"}:
            report.error(card, "review needs handoff_commit")
        if not editing and handoff != "not_required":
            report.error(card, "non-editing review needs handoff_commit: not_required")
        if not dated(card.scalar("handoff_record")):
            report.error(card, "review needs dated handoff_record with check results or observations")
        if editing and handoff == "working_tree" and card.scalar("assigned_to").lower() != "coordinator":
            report.error(card, "working_tree handoff is only allowed for direct coordinator work")
        if editing and handoff and handoff.lower() not in MISSING | {"not_required", "working_tree"}:
            if not git("cat-file", "-e", f"{handoff}^{{commit}}"):
                report.error(card, f"handoff_commit is not a local commit: {handoff}")

    if card.status == "done":
        editing = bool(card.items("files"))
        for field in ("branch", "base_commit", "worktree"):
            value = card.scalar(field)
            if editing and value.lower() in MISSING | {"not_required"}:
                report.error(card, f"done editing card must retain {field}")
            if not editing and value != "not_required":
                report.error(card, f"non-editing done card needs {field}: not_required")
        if editing:
            base = card.scalar("base_commit")
            if base and base.lower() not in MISSING | {"not_required"}:
                if not git("cat-file", "-e", f"{base}^{{commit}}"):
                    report.error(card, f"base_commit is not a local commit: {base}")
            worktree = card.scalar("worktree")
            if worktree and not Path(worktree).is_absolute():
                report.error(card, f"historical worktree path must be absolute: {worktree}")
            # Direct coordinator work retains the primary user checkout. A .git
            # file identifies a linked checkout, which still needs closeout.
            elif worktree and Path(worktree).resolve() in worktrees and not (
                card.scalar("assigned_to").lower() == "coordinator"
                and Path(worktree).resolve() == ROOT.resolve()
                and (ROOT / ".git").is_dir()
            ):
                report.error(card, f"done card still has a registered worker worktree: {worktree}")
        integration = card.scalar("integration_commit")
        if editing and integration.lower() in MISSING | {"not_required"}:
            report.error(card, "done editing card needs integration_commit")
        if not editing and integration != "not_required":
            report.error(card, "non-editing done card needs integration_commit: not_required")
        if editing and integration and integration.lower() not in MISSING | {"not_required"}:
            if not git("cat-file", "-e", f"{integration}^{{commit}}"):
                report.error(card, f"integration_commit is not a local commit: {integration}")
        for field in ("verification_record", "acceptance_record"):
            if not dated(card.scalar(field)):
                report.error(card, f"done card needs dated {field}")
        cleanup = card.scalar("worktree_cleanup_record")
        if editing and not dated(cleanup):
            report.error(card, "done editing card needs dated worktree_cleanup_record")
        if not editing and cleanup != "not_required":
            report.error(card, "non-editing done card needs worktree_cleanup_record: not_required")

    for scope in card.items("files"):
        if clean_scope(scope) is None:
            report.error(card, f"invalid or absolute edit scope: {scope!r}")


def check_dependencies(cards: dict[str, Card], report: Report) -> None:
    for card in cards.values():
        for dependency in card.items("depends_on"):
            if dependency not in cards:
                report.error(card, f"unknown dependency {dependency}")
            elif dependency == card.id:
                report.error(card, "card depends on itself")
            elif cards[dependency].status != "done":
                message = f"dependency {dependency} is {cards[dependency].status}, not done"
                if card.status in {"in_progress", "review", "done"} or (
                    card.status == "blocked" and card.scalar("assigned_to") not in UNASSIGNED
                ):
                    report.error(card, message)
                elif card.status == "approved":
                    report.warn(card, message + "; do not dispatch yet")

    state: dict[str, int] = {}

    def visit(card_id: str, trail: list[str]) -> None:
        if state.get(card_id) == 2:
            return
        if state.get(card_id) == 1:
            report.error(cards[card_id], "dependency cycle: " + " -> ".join(trail + [card_id]))
            return
        state[card_id] = 1
        for dependency in cards[card_id].items("depends_on"):
            if dependency in cards:
                visit(dependency, trail + [card_id])
        state[card_id] = 2

    for card_id in cards:
        visit(card_id, [])


def check_ownership(cards: dict[str, Card], report: Report) -> None:
    active = [card for card in cards.values() if card.status in ACTIVE_STATUSES and card.items("files")]
    for index, card in enumerate(active):
        scopes = [clean_scope(scope) for scope in card.items("files")]
        if card.scalar("assigned_to").lower() not in {"coordinator", "human"}:
            for scope in scopes:
                if scope and any(intersects(scope, owned) for owned in COORDINATOR_PATHS):
                    report.error(card, f"worker scope may include coordinator-owned path: {scope}")
        for other in active[index + 1 :]:
            for scope in scopes:
                for other_scope in (clean_scope(item) for item in other.items("files")):
                    if scope and other_scope and intersects(scope, other_scope):
                        report.error(card, f"active edit scope may overlap {other.id}: {scope} / {other_scope}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--target",
        metavar="ID:STATUS",
        help="check one card as if it had the proposed status, without editing it",
    )
    args = parser.parse_args()
    report = Report()
    cards: dict[str, Card] = {}
    for path in sorted(TASKS.glob("MC-*.md")):
        card = read_card(path, report)
        if card is None:
            continue
        if card.id in cards:
            report.error(card, f"duplicate ID also used by {cards[card.id].path.name}")
        else:
            cards[card.id] = card
    if not cards:
        report.error(TASKS, "no task cards found")
    if args.target:
        card_id, separator, status = args.target.partition(":")
        if not separator or status not in STATUSES:
            parser.error("--target must look like MC-001:in_progress or MC-001:done")
        if card_id not in cards:
            parser.error(f"unknown card ID: {card_id}")
        cards[card_id].fields["status"] = status
        print(f"Previewing {card_id} as {status}; no card was changed")
    worktrees = registered_worktrees()
    for card in cards.values():
        check_fields(card, report, worktrees)
    check_dependencies(cards, report)
    check_ownership(cards, report)
    for message in report.errors:
        print("ERROR " + message)
    for message in report.warnings:
        print("WARN  " + message)
    print(f"Checked {len(cards)} cards: {len(report.errors)} errors, {len(report.warnings)} warnings")
    return 1 if report.errors else 0


if __name__ == "__main__":
    sys.exit(main())
