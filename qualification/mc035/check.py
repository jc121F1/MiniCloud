"""Check a redacted, local MC-035 evidence directory. Never operate a host."""
import argparse
import hashlib
import json
from pathlib import Path
import re

ROWS = tuple(f"C01-{i:02}" for i in range(1, 12))
STAGES = ("installed", "signed_in", "launched", "ready", "http_verified", "log_verified",
          "deleted", "port_released")
DIGEST = r"sha256:[0-9a-f]{64}"


def template():
    return {
        "revision": None, "platform": None, "fresh_host": None,
        "manifest_digest": None, "docker_image_id": None,
        "deploy": {"ok": None, "ready": None, "instance": {
            "state": None, "readiness": None, "hostAddress": None,
            "assignedHostPort": None, "imageDigest": None}},
        "http_status": None,
        "build": {"expected": None, "http": None, "startup": None},
        "elapsed_ms": dict.fromkeys(STAGES),
        "pulls_ms": {"application": None, "infrastructure": None},
        "requirements": {row: "open" for row in ROWS},
    }


def unique(pairs):
    data = dict(pairs)
    if len(data) != len(pairs):
        raise ValueError("duplicate key")
    return data


def load(path):
    data = json.loads(path.read_bytes(), object_pairs_hook=unique)
    if type(data) is not dict:
        raise ValueError("expected an object")
    return data


def check(folder):
    record = load(folder / "trial.json")
    example = template()
    if record.keys() != example.keys():
        raise ValueError("invalid trial keys")
    for key in ("elapsed_ms", "pulls_ms", "requirements", "deploy", "build"):
        section = record[key]
        if type(section) is not dict or section.keys() != example[key].keys():
            raise ValueError("invalid section")

    deploy = record["deploy"]
    instance = deploy["instance"]
    if type(instance) is not dict or instance.keys() != example["deploy"]["instance"].keys():
        raise ValueError("invalid instance")

    gaps = []

    def require(condition, label):
        if not condition:
            gaps.append(label)

    require(isinstance(record["revision"], str) and re.fullmatch("[0-9a-f]{40}", record["revision"]), "revision")
    require(record["platform"] == "linux/amd64", "platform")
    require(record["fresh_host"] is True, "fresh host declaration")
    inventory = folder / "before.txt"
    require(inventory.is_file() and not inventory.read_bytes().strip(), "empty image inventory")

    require(deploy["ok"] is True and deploy["ready"] is True and instance["state"] == "RUNNING"
            and instance["readiness"] == "READY", "ready deployment")
    port = instance["assignedHostPort"]
    require(instance["hostAddress"] == "127.0.0.1" and type(port) is int and 1024 <= port <= 65535,
            "loopback endpoint")
    require(type(record["http_status"]) is int and record["http_status"] == 200, "HTTP 200")
    build = record["build"]
    require(isinstance(build["expected"], str) and build["expected"].strip()
            and build["expected"] == build["http"] == build["startup"], "matching build IDs")

    manifest = folder / "manifest.json"
    if manifest.is_file():
        actual = "sha256:" + hashlib.sha256(manifest.read_bytes()).hexdigest()
        require(record["manifest_digest"] == actual, "registry manifest digest")
        parsed = load(manifest)
        config = parsed.get("config")
        image = config.get("digest") if type(config) is dict else None
        require(parsed.get("schemaVersion") == 2 and isinstance(parsed.get("layers"), list)
                and re.fullmatch(DIGEST, str(image)) and image == record["docker_image_id"]
                and image == instance["imageDigest"], "manifest config, Docker ID and API digest")
    else:
        gaps.append("platform manifest")

    times = [record["elapsed_ms"][key] for key in STAGES]
    ordered = all(type(n) is int and n > 0 for n in times) and times == sorted(times)
    require(ordered, "ordered elapsed milliseconds")
    require(ordered and times[-1] < 900_000, "total below 900 seconds")
    for group, limit in (("infrastructure", times[0]), ("application", times[2])):
        interval = record["pulls_ms"][group]
        lower = 0 if group == "infrastructure" else times[1]
        require(ordered and type(interval) is list and len(interval) == 2
                and all(type(n) is int for n in interval) and lower <= interval[0] < interval[1] <= limit,
                group + " pull interval")

    for key in ROWS:
        path = folder / (key + ".txt")
        require(record["requirements"][key] == "pass" and path.is_file() and path.read_bytes().strip(), key)
    return gaps


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--template", action="store_true")
    mode.add_argument("--check", type=Path, metavar="DIRECTORY")
    args = parser.parse_args()
    if args.template:
        print(json.dumps(template(), indent=2))
        return 0
    try:
        gaps = check(args.check)
    except (OSError, ValueError, RecursionError):
        print(json.dumps({"result": "invalid", "reason": "Check files and JSON structure"}))
        return 2
    print(json.dumps({"result": "open" if gaps else "ready_for_review", "gaps": gaps}))
    return int(bool(gaps))


if __name__ == "__main__":
    raise SystemExit(main())
