"""Install or resume the trusted single-host development deployment."""
import argparse
import fcntl
import getpass
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import socket
import subprocess
import sys
import tempfile
import time

ROOT = Path(__file__).resolve().parents[1]
HOME = Path.home() / ".local/share/minicloud-dev"
STATE = HOME / "installation.json"
IMAGE = "eclipse-temurin:25-jdk"
DEFAULT_WORKLOAD = "jc121f1/alpine"


def docker(*args, timeout=30, stdin=None):
    return subprocess.run(["docker", "--host", "unix:///var/run/docker.sock", *args],
                          check=True, timeout=timeout, text=True, input=stdin, stdout=subprocess.PIPE).stdout.strip()


def save(state):
    with tempfile.NamedTemporaryFile(dir=HOME, mode="w", delete=False) as tmp:
        json.dump(state, tmp)
        tmp.flush()
        os.fsync(tmp.fileno())
    os.replace(tmp.name, STATE)
    directory = os.open(HOME, os.O_DIRECTORY)
    try:
        os.fsync(directory)
    finally:
        os.close(directory)


def package(uid):
    if (HOME / "control.jar").is_file():
        return
    print("Building with Java 25 in Docker...", flush=True)
    with tempfile.TemporaryDirectory(dir=HOME) as work:
        docker("run", "--rm", "--user", uid, "-v", f"{ROOT}:/source:ro",
               "-v", f"{work}:/output", "-w", "/tmp", "-e", "GRADLE_USER_HOME=/tmp/cache",
               IMAGE, "sh", "-ec",
               "cp -R /source/gradle /source/gradlew /source/*.kts /source/gradle.properties "
               "/source/config /source/src . && sh gradlew --no-daemon --max-workers=4 shadowJar "
               "&& cp build/libs/*-all.jar /output/control.jar", timeout=1200)
        os.replace(Path(work) / "control.jar", HOME / "control.jar")


def api(port, path, body=None, token=None):
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=5)
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    try:
        payload = json.dumps(body) if body is not None else None
        conn.request("POST" if payload else "GET", path, payload, headers)
        response = conn.getresponse()
        return response.status, json.loads(response.read()) if response.status == 200 else None
    finally:
        conn.close()


def start(project, uid, images=()):
    os.environ.update(MC_HOME=str(HOME), MC_UID=uid, MC_ALLOWED_IMAGES=",".join([DEFAULT_WORKLOAD, *images]))
    compose = ("compose", "--env-file", "/dev/null", "-p", project,
               "-f", str(ROOT / "install/compose.yaml"))
    if "control" not in docker(*compose, "ps", "--services", "--status", "running").splitlines():
        for port in range(7070, 7073):
            try:
                with socket.socket() as probe:
                    probe.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
                    probe.bind(("127.0.0.1", port))
                    probe.listen()
            except OSError:
                sys.exit(f"Free loopback port {port} and retry.")
    package(uid)
    print("Starting metadata and control services...", flush=True)
    docker(*compose, "up", "-d", "--wait", "--wait-timeout", "90", timeout=240)
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        try:
            if (api(7070, "/v1/instances")[0] == 401
                    and api(7071, "/users/describe", {})[0] == 401
                    and api(7072, "/policies")[0] == 401):
                return
        except (OSError, http.client.HTTPException):
            pass
        time.sleep(1)
    sys.exit("Service checks failed. Inspect minicloud-dev-control and metadata logs, then retry.")


def read_metadata(operation, query):
    return json.loads(docker(
        "exec", "-i", "minicloud-dev-metadata", "curl", "-fsS", "--max-time", "5",
        "--aws-sigv4", "aws:amz:us-east-1:dynamodb", "-u", "dummy:dummy",
        "-H", "Content-Type: application/x-amz-json-1.0",
        "-H", f"X-Amz-Target: DynamoDB_20120810.{operation}", "-d", "@-", "http://localhost:8000/",
        stdin=json.dumps(query)))


def registration(email):
    # Login cannot distinguish an empty email index from a backend error.
    # Only during bootstrap, check the local base table with a strong read.
    query = dict(TableName="MiniCloudUserStore", ConsistentRead=True,
                 ProjectionExpression="userId,accountId", FilterExpression="email = :email",
                 ExpressionAttributeValues={":email": {"S": email}})
    result = read_metadata("Scan", query)
    if result.get("LastEvaluatedKey") or len(result["Items"]) > 1:
        sys.exit("Incomplete or ambiguous metadata lookup. Cannot confirm first owner.")
    if result["Items"]:
        item = result["Items"][0]
        account_id = item["accountId"]["S"]
        account = read_metadata("GetItem", dict(TableName="MiniCloudIdentityStore", ConsistentRead=True,
                                                ProjectionExpression="ownerId", Key={"accountId": {"S": account_id}}))
        if account.get("Item", {}).get("ownerId") != item["userId"]:
            sys.exit("Conflict. Registration does not match an account owner.")
        return [item["userId"]["S"], account_id]
    return None


def claim(state, email, password):
    credentials = dict(email=email, password=password)
    if state.get("email", email) != email:
        sys.exit("Conflict. Resume with the original owner.")
    if "owner" not in state:
        # Only the original operator can resume an uncertain create. Remove
        # the temporary verifier once we have immutable user and account IDs.
        verifier = hashlib.scrypt(password.encode(), salt=state["project"].encode(),
                                  n=16384, r=8, p=1).hex()
        if "email" in state and not secrets.compare_digest(state["pending"], verifier):
            sys.exit("Conflict. Resume with the original owner credentials.")
        existing = registration(email)
        if existing:
            if "email" not in state:
                sys.exit("Choose an unused email. Existing users cannot claim setup.")
            status, session = api(7071, "/users/login", credentials)
            if status != 200 or [session["subjectId"], session["accountId"]] != existing:
                sys.exit("Pending owner login failed. Check metadata and retry.")
            state["owner"] = existing
        else:
            fresh = "email" not in state
            state.update(email=email, pending=verifier)
            save(state)
            status, created = api(7071, "/users/create", dict(userEmail=email, password=password))
            if fresh and status in (400, 401, 403, 409, 422):
                del state["pending"], state["email"]
                save(state)
                sys.exit("Registration rejected. Check the email and password and retry.")
            if status != 200:
                sys.exit("Registration outcome unknown. Retry with original credentials.")
            state["owner"] = [created["userId"], created["accountId"]]
        del state["pending"]
        save(state)
    for _ in range(5):
        status, session = api(7071, "/users/login", credentials)
        if status == 200:
            break
        time.sleep(1)
    else:
        sys.exit("Login failed. Verify original credentials and metadata availability.")
    owner = [session["subjectId"], session["accountId"]]
    if state["owner"] != owner:
        sys.exit("Conflict. Login does not match the installed owner.")
    if api(7070, "/v1/instances", token=session["token"])[0] != 200:
        sys.exit("Instance list failed. Check metadata and owner access.")
    print("Owner verified, instances accessible.", *owner)


def install(images=()):
    for image in images:
        # The same shape as the control plane accepts, limited to content that cannot move.
        if not re.fullmatch(r"[a-z0-9][a-z0-9._/-]*(:[0-9]+/[a-z0-9._/-]+)?@sha256:[a-f0-9]{64}", image):
            sys.exit(f"Approve a pinned image as repository@sha256:digest, not {image!r}.")
    if not shutil.which("docker"):
        sys.exit("Install Docker Engine and Compose v2.")
    info = docker("info", "--format", "{{json .SecurityOptions}}")
    uid = "0" if "name=rootless" in info else str(os.getuid())
    docker("compose", "version")
    HOME.mkdir(mode=0o700, parents=True, exist_ok=True)
    if HOME.is_symlink() or HOME.stat().st_mode & 0o077 or HOME.stat().st_uid != os.getuid():
        sys.exit(f"Require a private operator directory (0700) at {HOME}.")
    with (HOME / "lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            sys.exit("Conflict. Another installation is running.")
        data = HOME / "data"
        if not STATE.exists():
            if data.exists():
                sys.exit("Installation record missing. Restore it before retrying.")
            save({"project": "mc" + secrets.token_hex(12)})
        state = json.loads(STATE.read_text())
        if data.is_symlink():
            sys.exit("Use a local metadata directory, not a symlink.")
        if "email" in state and not (data / "shared-local-instance.db").is_file():
            sys.exit("Metadata missing. Restore the original data directory.")
        data.mkdir(exist_ok=True)
        with tempfile.TemporaryFile(dir=data):
            pass
        approved = sorted({*state.get("images", []), *images})
        if approved != state.get("images", []):
            state["images"] = approved
            save(state)
        start(state["project"], uid, approved)
        email = input("Owner email: ").strip()
        password = getpass.getpass("Owner password: ") if sys.stdin.isatty() else input()
        if not email or not password.strip():
            sys.exit("Email and password required.")
        claim(state, email, password)


if __name__ == "__main__":
    options = argparse.ArgumentParser(description=__doc__)
    options.add_argument("--allow-image", action="append", default=[], metavar="REPOSITORY@SHA256",
                         help="also approve this pinned workload image; repeatable and remembered")
    try:
        install(options.parse_args().allow_image)
    except (subprocess.SubprocessError, OSError, ValueError, KeyError, EOFError, http.client.HTTPException) as error:
        sys.exit(f"Setup failed ({error}). Check local Docker, metadata, ports and writable storage at {HOME}.")
