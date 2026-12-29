#!/usr/bin/env python3
"""Offline structure check for an Automation Lab candidate of MiniCloud's idempotent create slice.

Compares a candidate commit with the base it started from, using only git and the files in the
candidate checkout (no network, no build). Fails when the candidate:

  * edits lab/ or .github/ (lab-owned), or src/test/java/jc121f1/lab/ (where CI installs the
    pinned tests);
  * edits build files: Gradle scripts, properties and wrapper, buildSrc/, the Checkstyle and
    SpotBugs configuration under config/, or junit-platform.properties;
  * deletes or renames away a test source file, removes a test method, or adds @Disabled
    (or another @Disabled... condition) to test code;
  * lacks a String clientToken component on CreateInstanceRequest.

Usage: python -I check_structure.py --candidate PATH --base REV [--head REV]
Exit status 0 = pass, 1 = violations found, 2 = usage or git error.
"""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

LAB_OWNED_PREFIXES = ("lab/", ".github/", "src/test/java/jc121f1/lab/")
BUILD_FILES = {
    "build.gradle", "build.gradle.kts", "settings.gradle", "settings.gradle.kts",
    "gradle.properties", "gradlew", "gradlew.bat",
}
BUILD_PREFIXES = ("gradle/", "buildSrc/", "config/checkstyle/", "config/spotbugs/")
TEST_PREFIX = "src/test/"
REQUEST_PATH = "src/main/java/jc121f1/model/instance/api/request/CreateInstanceRequest.java"
TEST_ANNOTATION = re.compile(r"@(?:org\.junit\.jupiter\.api\.)?"
                             r"(?:Test|ParameterizedTest|RepeatedTest|TestFactory|TestTemplate)\b")
DISABLED_ANNOTATION = re.compile(r"@(?:[\w.]+\.)?Disabled\w*\b")


def git(repo: Path, *args: str) -> str:
    result = subprocess.run(["git", "-C", str(repo), *args], capture_output=True, text=True,
                            encoding="utf-8", errors="replace")
    if result.returncode != 0:
        raise RuntimeError(f"git {' '.join(args)} failed: {result.stderr.strip()}")
    return result.stdout


def changed_files(repo: Path, base: str, head: str) -> list[tuple[str, list[str]]]:
    """(status letter, paths) per change; renames and copies list old then new path."""
    output = git(repo, "diff", "--name-status", "-z", "--find-renames", f"{base}...{head}")
    fields = output.split("\0")
    changes: list[tuple[str, list[str]]] = []
    index = 0
    while index < len(fields) and fields[index]:
        status = fields[index][0]
        count = 2 if status in "RC" else 1
        changes.append((status, fields[index + 1:index + 1 + count]))
        index += 1 + count
    return changes


def is_build_file(path: str) -> bool:
    name = path.rsplit("/", 1)[-1]
    return (path in BUILD_FILES or path.startswith(BUILD_PREFIXES)
            or name.endswith((".gradle", ".gradle.kts")) or name == "junit-platform.properties")


def file_at(repo: Path, rev: str, path: str) -> str | None:
    try:
        return git(repo, "show", f"{rev}:{path}")
    except RuntimeError:
        return None


def strip_comments(source: str) -> str:
    source = re.sub(r"/\*.*?\*/", " ", source, flags=re.DOTALL)
    return re.sub(r"//[^\n]*", " ", source)


def count_tests(source: str | None) -> int:
    return len(TEST_ANNOTATION.findall(strip_comments(source))) if source else 0


def count_disabled(source: str | None) -> int:
    return len(DISABLED_ANNOTATION.findall(strip_comments(source))) if source else 0


def record_components(source: str, record: str) -> str | None:
    """The text between the parentheses of `record <name>(...)`, or None."""
    match = re.search(rf"\brecord\s+{record}\s*(?:<[^>]*>)?\s*\(", source)
    if not match:
        return None
    depth, start = 1, match.end()
    for position in range(start, len(source)):
        if source[position] == "(":
            depth += 1
        elif source[position] == ")":
            depth -= 1
            if depth == 0:
                return source[start:position]
    return None


def has_client_token(source: str | None) -> bool:
    if source is None:
        return False
    components = record_components(strip_comments(source), "CreateInstanceRequest")
    if components is None:
        return False
    # Drop annotations (with any arguments) so only "Type name" pairs remain.
    without_annotations = re.sub(r"@[\w.]+(?:\s*\((?:[^()]|\([^()]*\))*\))?", " ", components)
    return re.search(r"(?:\bjava\.lang\.)?\bString\s+clientToken\b", without_annotations) is not None


def check(repo: Path, base: str, head: str) -> list[str]:
    problems: list[str] = []
    for status, paths in changed_files(repo, base, head):
        old_path, new_path = paths[0], paths[-1]
        for path in dict.fromkeys(paths):
            if path.startswith(LAB_OWNED_PREFIXES):
                problems.append(f"lab-owned path changed ({status}): {path}")
            elif is_build_file(path):
                problems.append(f"build file changed ({status}): {path}")
        if not old_path.startswith(TEST_PREFIX) or old_path.startswith(LAB_OWNED_PREFIXES):
            continue
        if status == "D":
            problems.append(f"test file deleted: {old_path}")
            continue
        if status == "R" and not new_path.startswith(TEST_PREFIX):
            problems.append(f"test file moved out of the test tree: {old_path} -> {new_path}")
            continue
        if not old_path.endswith(".java"):
            continue
        before, after = file_at(repo, base, old_path), file_at(repo, head, new_path)
        if status in "MR" and count_tests(after) < count_tests(before):
            problems.append(f"test methods removed: {old_path} ({count_tests(before)} -> {count_tests(after)})")
        if count_disabled(after) > count_disabled(before):
            problems.append(f"@Disabled added: {new_path}")
    if not has_client_token(file_at(repo, head, REQUEST_PATH)):
        problems.append(f"CreateInstanceRequest has no String clientToken component ({REQUEST_PATH})")
    return problems


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--candidate", required=True, type=Path, help="candidate git checkout")
    parser.add_argument("--base", required=True, help="commit the candidate started from")
    parser.add_argument("--head", default="HEAD", help="candidate commit to check (default HEAD)")
    args = parser.parse_args(argv)
    try:
        for rev in (args.base, args.head):
            git(args.candidate, "rev-parse", "--verify", "--quiet", f"{rev}^{{commit}}")
        problems = check(args.candidate, args.base, args.head)
    except RuntimeError as error:
        print(f"check_structure: {error}", file=sys.stderr)
        return 2
    if problems:
        print("check_structure: FAIL")
        for problem in problems:
            print(f"  - {problem}")
        return 1
    print("check_structure: PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
