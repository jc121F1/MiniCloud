#!/usr/bin/env python3
"""Manage MiniCloud instances, users and credentials.

Prints exactly one JSON object. See README.md for exit codes and recovery.
"""
import argparse
import contextlib
import datetime
import fcntl
import getpass
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import sys
import tempfile
import time
from urllib.parse import quote, urlencode, urlsplit
import uuid

USAGE, DENIED, FAILED, NOT_READY, UNKNOWN, REJECTED = 2, 3, 4, 5, 6, 7
TOKEN_CONFLICT = "clientToken was already used with different parameters"
UNREACHABLE = (OSError, http.client.HTTPException, ValueError)
POLL_SECONDS = 1


class Unexpected(ValueError):
    """An answer that did not come from the MiniCloud v1 API, such as a gateway page."""


class Failure(Exception):
    def __init__(self, code, kind, message, recovery, **details):
        super().__init__(message)
        self.code = code
        self.report = dict(ok=False, error=kind, message=message, recovery=recovery,
                           outcomeUnknown=details.pop("outcomeUnknown", False), **details)


def base_url(variable, default):
    value = os.environ.get(variable, default).rstrip("/")
    try:
        url = urlsplit(value)
        url.port  # Raises for an invalid port.
    except ValueError:
        url = urlsplit("")
    local = url.hostname in ("127.0.0.1", "localhost", "::1")
    if url.scheme not in ("http", "https") or not url.hostname or url.path or url.username \
            or (url.scheme == "http" and not local):
        raise Failure(USAGE, "configuration", f"{variable} must be a loopback http or an https origin",
                      f"Correct or unset {variable}.")
    return value


def send(base, method, path, body=None, token=None, timeout=15):
    """Connects directly. Proxies and redirects could disclose credentials."""
    url = urlsplit(base)
    connect = http.client.HTTPSConnection if url.scheme == "https" else http.client.HTTPConnection
    conn = connect(url.hostname, url.port, timeout=timeout)
    headers = {"Authorization": "Bearer " + token} if token else {}
    payload = None
    if body is not None:
        payload = json.dumps(body)
        headers["Content-Type"] = "application/json"
    try:
        conn.request(method, path, payload, headers)
        response = conn.getresponse()
        content = response.read()
        try:
            return response.status, json.loads(content) if content else None
        except ValueError:
            raise Unexpected(f"HTTP {response.status} did not come from the MiniCloud v1 API") from None
    finally:
        conn.close()


def unreachable(error, message, recovery, **details):
    if isinstance(error, Unexpected):
        message, recovery = str(error), "Check the service address, and that the installed MiniCloud is as new as this client."
    return Failure(UNKNOWN, "unavailable", message, recovery, **details)


def rejected(status, body):
    body = body if isinstance(body, dict) else {}
    code, kind = (DENIED, "denied") if status in (401, 403) else (REJECTED, "rejected")
    if status >= 500:
        code, kind = UNKNOWN, "unavailable"
    return Failure(code, kind, body.get("message") or f"HTTP {status}",
                   body.get("recovery") or "Check the request and service, then retry.", statusCode=status,
                   requestId=body.get("requestId"), fields=body.get("fields") or [],
                   outcomeUnknown=bool(body.get("outcomeUnknown")))


class Api:
    def __init__(self, deadline):
        self.deadline = deadline
        self.url = base_url("MINICLOUD_API_URL", "http://127.0.0.1:7070")
        auth = base_url("MINICLOUD_AUTH_URL", "http://127.0.0.1:7071")
        credential, secret = (os.environ.get("MINICLOUD_CREDENTIAL_" + key) for key in ("ID", "SECRET"))
        email, password = (os.environ.get("MINICLOUD_" + key) for key in ("EMAIL", "PASSWORD"))
        if credential and secret:
            path, body = "/credentials/exchange", dict(credentialId=credential, secret=secret)
        elif email and (password or sys.stdin.isatty()):
            # getpass writes its prompt to the terminal, which keeps stdout machine readable.
            path, body = "/users/login", dict(email=email, password=password or getpass.getpass("MiniCloud password: "))
        else:
            raise Failure(USAGE, "configuration", "No credentials supplied",
                          "Set MINICLOUD_CREDENTIAL_ID and MINICLOUD_CREDENTIAL_SECRET, or MINICLOUD_EMAIL.")
        try:
            status, session = send(auth, "POST", path, body, timeout=self.remaining(15))
            if status == 200:
                self.token, self.account = session["token"], session["accountId"]
                if not all(isinstance(value, str) and value.strip() for value in (self.token, self.account)):
                    raise ValueError
        except (*UNREACHABLE, KeyError, TypeError):
            raise Failure(UNKNOWN, "unavailable", "No usable answer from the auth service",
                          "Check that MiniCloud is running, then retry.") from None
        if status != 200:
            raise rejected(status, {})

    def remaining(self, limit):
        return max(1, min(limit, self.deadline - time.monotonic()))

    def call(self, method, path="", body=None, limit=15):
        status, answer = send(self.url, method, "/v1/instances" + path, body, self.token, self.remaining(limit))
        # Every v1 error carries a request ID. Anything else proves nothing about the instance.
        known = (isinstance(answer, dict) and (status == 200 or answer.get("requestId"))) or (
            status == 200 and method == "GET" and path.startswith("?") and isinstance(answer, list))
        if status not in (202, 204) and not known:
            raise Unexpected(f"HTTP {status} did not come from the MiniCloud v1 API")
        return status, answer

    def observe(self, instance_id, deadline):
        """Reads are safe to repeat, so ride out a controller restart until the deadline."""
        while True:
            try:
                status, body = self.call("GET", "/" + quote(instance_id, safe=""))
                if status == 200:
                    return body
                failure = rejected(status, body)
            except UNREACHABLE as error:
                status, failure = 500, unreachable(error, "Cannot reach the instance service",
                                                   "Check that MiniCloud is running, then retry.")
            if status < 500 or not pause(deadline):
                failure.report["instanceId"] = instance_id
                raise failure

    def diagnostics(self, instance_id, **query):
        suffix = "?" + urlencode(query) if query else ""
        return self.call("GET", f"/{quote(instance_id, safe='')}/diagnostics{suffix}")


def pause(deadline):
    remaining = deadline - time.monotonic()
    if remaining <= 0:
        return False
    time.sleep(min(POLL_SECONDS, remaining))
    return True


def load_spec(path):
    try:
        spec = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        raise Failure(USAGE, "configuration", f"Cannot read {path}: {error}", "Correct the workload file.") from None
    return validate_spec(spec)


def validate_spec(spec):
    if not isinstance(spec, dict) or "clientToken" in spec:
        raise Failure(USAGE, "configuration", "The workload must be a JSON object without clientToken",
                      "Remove clientToken. The state file supplies it.")
    if not re.fullmatch(r"[^@\s]+@sha256:[0-9a-f]{64}", str(spec.get("image"))):
        raise Failure(USAGE, "configuration", "Pin the image as repository@sha256:digest",
                      "Look up the digest, ask the operator to approve that reference, and use it in the workload.")
    return spec


def load_state(path):
    try:
        state = json.loads(Path(path).read_text(encoding="utf-8"))
        for key in ("api", "account", "workload", "clientToken"):
            if not isinstance(state[key], str):
                raise ValueError(f"invalid {key}")
        if state["version"] != 1 or state["phase"] not in ("pending", "created", "rejected", "deleted") \
                or (state["instanceId"] is None and state["phase"] == "created"):
            raise ValueError("unsupported contents")
        return state
    except FileNotFoundError:
        return None
    except (OSError, ValueError, KeyError, TypeError) as error:
        raise Failure(USAGE, "state", f"Cannot use {path}: {error}", "Restore the original state file.") from None


def save_state(path, state, code=UNKNOWN):
    """The token must survive a crash before the server can act on it."""
    path = Path(path)
    try:
        with tempfile.NamedTemporaryFile("w", dir=path.parent, prefix=path.name, delete=False) as tmp:
            json.dump(state, tmp)
            tmp.flush()
            os.fsync(tmp.fileno())
        os.replace(tmp.name, path)
        directory = os.open(path.parent, os.O_DIRECTORY)
        try:
            os.fsync(directory)
        finally:
            os.close(directory)
    except OSError as error:
        raise Failure(code, "state", f"Cannot save {path}: {error}", "Make the directory writable, then repeat the same "
                      "command. Keep the existing state file.", outcomeUnknown=code == UNKNOWN,
                      instanceId=state["instanceId"]) from None


@contextlib.contextmanager
def locked(path):
    try:
        lock = open(f"{path}.lock", "a")
    except OSError as error:
        raise Failure(USAGE, "state", f"Cannot write beside {path}: {error}", "Choose a writable directory.") from None
    with lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            raise Failure(USAGE, "busy", "Another command is using this state file",
                          "Wait for it to finish, then retry.") from None
        yield


def same_owner(state, api):
    """Tokens belong to an account. Under another one, a refusal would not show that nothing was created."""
    if state["api"] != api.url:
        raise Failure(USAGE, "state", f"This state belongs to {state['api']}",
                      "Set MINICLOUD_API_URL to that address or use another state file.")
    if state["account"] != api.account:
        raise Failure(USAGE, "state", f"This state belongs to account {state['account']}",
                      "Sign in to that account or use another state file.")


def create(api, spec, path, state, fresh, deadline):
    # Only a first attempt that the server refused is certain to have created nothing.
    certain = fresh
    body = dict(spec, clientToken=state["clientToken"])
    while True:
        try:
            # A pull may take a minute. Replays wait on the server for the original attempt.
            status, answer = api.call("POST", body=body, limit=90)
            failure = rejected(status, answer)
        except UNREACHABLE:
            status, failure = 500, Failure(UNKNOWN, "unknown", "No confirmed answer to the create request", "")
        if status == 200:
            state.update(phase="created", instanceId=answer["id"])
            save_state(path, state)
            return
        if status < 500:
            if certain or (status in (400, 409) and str(failure) != TOKEN_CONFLICT):
                save_state(path, dict(state, phase="rejected"))
            raise failure
        certain = False
        if not pause(deadline):
            failure.code = UNKNOWN
            failure.report.update(outcomeUnknown=True, recovery="Repeat the same deploy command with this state file. "
                                                               "It reuses the original token.")
            raise failure


def explain(api, instance_id):
    try:
        status, body = api.diagnostics(instance_id, tail=20)
        return body if status == 200 else {"unavailable": rejected(status, body).report["message"]}
    except UNREACHABLE as error:
        return {"unavailable": str(unreachable(error, "Cannot reach the instance service", ""))}


def wait_ready(api, instance_id, deadline, accept_running):
    running_since = None
    while True:
        instance = api.observe(instance_id, deadline)
        state, reason = instance["state"], instance["readinessReason"]
        details = dict(instanceId=instance_id, instance=instance)
        if state == "RUNNING" and instance["readiness"] == "READY":
            return dict(ready=True, **details)
        if state in ("STOPPED", "MISSING", "DELETING") or reason in ("FAILED", "IMAGE_MISMATCH", "PORT_MISMATCH"):
            if reason == "STOPPED":
                raise Failure(FAILED, "stopped", "The instance is stopped", "Run start, or delete it.",
                              diagnostics=explain(api, instance_id), **details)
            raise Failure(FAILED, "launch_failed", f"The workload is not running ({reason})",
                          "Read diagnostics, delete the instance, correct the workload and deploy again.",
                          diagnostics=explain(api, instance_id), **details)
        if state == "RUNNING" and reason == "NO_HEALTH_CHECK":
            # Give a process that exits immediately time to do so.
            running_since = running_since or time.monotonic()
            if time.monotonic() - running_since >= 2 * POLL_SECONDS:
                if accept_running:
                    return dict(ready=None, **details)
                raise Failure(NOT_READY, "readiness_unknown", "The image defines no health check",
                              "Add a HEALTHCHECK, or repeat with --accept-running and test the application yourself.",
                              **details)
        else:
            running_since = None
        if not pause(deadline):
            raise Failure(NOT_READY, "timeout", f"Not ready before the deadline ({reason})",
                          "Repeat the command to keep waiting, read logs, or delete the instance.",
                          diagnostics=explain(api, instance_id), **details)


def deploy(args, deadline):
    spec = load_spec(args.workload)
    digest = hashlib.sha256(json.dumps(spec, sort_keys=True).encode()).hexdigest()
    with locked(args.state):
        state = load_state(args.state)
        fresh = state is None or state["phase"] in ("rejected", "deleted")
        if not fresh and state["workload"] != digest:
            raise Failure(USAGE, "state", "The workload changed since this state was recorded",
                          "Restore the original workload, delete that instance first, or use another state file.")
        api = Api(deadline)
        if fresh:
            state = dict(version=1, phase="pending", api=api.url, account=api.account, workload=digest,
                         clientToken=uuid.uuid4().hex, instanceId=None)
            save_state(args.state, state, USAGE)
        same_owner(state, api)
        if state["phase"] == "pending":
            create(api, spec, args.state, state, fresh, deadline)
        return wait_ready(api, state["instanceId"], deadline, args.accept_running)


@contextlib.contextmanager
def target(args, deadline, reading=False):
    """Yields the API, the exact instance ID and the state, if there is one."""
    if args.id:
        yield Api(deadline), args.id, None
        return
    # Reads stay available while a deploy is still waiting.
    with contextlib.nullcontext() if reading else locked(args.state):
        state = load_state(args.state)
        if state is None:
            raise Failure(USAGE, "state", f"No state at {args.state}", "Check the path, or use --id.")
        if state["phase"] == "pending":
            raise Failure(UNKNOWN, "unknown", "The create request was never confirmed",
                          "Repeat the original deploy command to learn the instance ID first.", outcomeUnknown=True)
        if state["phase"] != "created":
            yield None, state["instanceId"], state
            return
        api = Api(deadline)
        same_owner(state, api)
        yield api, state["instanceId"], state


def existing(api, instance_id):
    if api is None:
        raise Failure(REJECTED, "absent", "This state has no instance", "Deploy the workload first.",
                      instanceId=instance_id)


def status(args, deadline):
    with target(args, deadline, reading=True) as (api, instance_id, _):
        existing(api, instance_id)
        return dict(instanceId=instance_id, instance=api.observe(instance_id, deadline))


def logs(args, deadline):
    query = {key: value for key, value in (("tail", args.tail), ("since", args.since)) if value is not None}
    with target(args, deadline, reading=True) as (api, instance_id, _):
        existing(api, instance_id)
        try:
            code, body = api.diagnostics(instance_id, **query)
        except UNREACHABLE as error:
            raise unreachable(error, "Cannot reach the instance service", "Retry the read.",
                              instanceId=instance_id) from None
        if code != 200:
            failure = rejected(code, body)
            failure.report["instanceId"] = instance_id
            raise failure
        return dict(instanceId=instance_id, diagnostics=body)


def change(api, instance_id, action, settled, deadline):
    """Requests one transition. After any doubtful answer, trust only the observed state."""
    try:
        code, body = api.call("POST", f"/{quote(instance_id, safe='')}/{action}")
        failure = None if code == 202 else rejected(code, body)
    except UNREACHABLE:
        code, failure = 500, Failure(UNKNOWN, "unknown", f"No confirmed answer to {action}",
                                     "Repeat the command. It checks the current state.", outcomeUnknown=True)
    if failure is None:
        return
    failure.report["instanceId"] = instance_id
    if code != 409 and code < 500:
        raise failure
    if api.observe(instance_id, deadline)["state"] not in settled:
        raise failure


def stop(args, deadline):
    with target(args, deadline) as (api, instance_id, _):
        existing(api, instance_id)
        change(api, instance_id, "stop", ("STOPPED", "STOPPING"), deadline)
        while True:
            instance = api.observe(instance_id, deadline)
            if instance["state"] == "STOPPED":
                return dict(instanceId=instance_id, instance=instance)
            if not pause(deadline):
                raise Failure(NOT_READY, "timeout", "Not stopped before the deadline", "Repeat the command.",
                              instanceId=instance_id, instance=instance)


def start(args, deadline):
    with target(args, deadline) as (api, instance_id, _):
        existing(api, instance_id)
        change(api, instance_id, "start", ("RUNNING", "STARTING"), deadline)
        return wait_ready(api, instance_id, deadline, args.accept_running)


def delete(args, deadline):
    with target(args, deadline) as (api, instance_id, state):
        if api is None:
            return dict(instanceId=instance_id, deleted=True, alreadyAbsent=True)
        # An ID recorded by create once existed here. One typed by hand might be a mistake.
        recorded = state is not None
        while True:
            try:
                code, body = api.call("DELETE", "/" + quote(instance_id, safe=""), limit=60)
                failure = rejected(code, body) if code != 204 else None
            except UNREACHABLE:
                code, failure = 500, Failure(UNKNOWN, "unknown", "No confirmed answer to delete", "")
            if code == 204 or (code == 404 and recorded):
                if recorded:
                    save_state(args.state, dict(state, phase="deleted"))
                return dict(instanceId=instance_id, deleted=True, alreadyAbsent=code == 404)
            failure.report["instanceId"] = instance_id
            if code < 500 and code != 409:
                raise failure
            # Deleting an exact ID is repeatable. A conflict means another operation is still settling.
            if not pause(deadline):
                failure.report.update(outcomeUnknown=code >= 500,
                                      recovery="Repeat the same delete command. It targets only this instance.")
                raise failure


def login(args, deadline):
    return dict(accountId=Api(deadline).account)


def openapi(args, deadline):
    api = Api(deadline)
    try:
        code, spec = send(api.url, "GET", "/openapi", token=api.token)
    except UNREACHABLE as error:
        raise unreachable(error, "Cannot read OpenAPI", "Retry the read.") from None
    if code != 200:
        raise rejected(code, {})
    if not isinstance(spec, dict) or not str(spec.get("openapi")).startswith("3.") or not spec.get("paths"):
        raise Unexpected("No OpenAPI 3 specification")
    return dict(spec=spec)


def instances(api, limit, after):
    query = dict(limit=limit)
    if after:
        query["after"] = after
    try:
        code, rows = api.call("GET", "?" + urlencode(query))
    except UNREACHABLE as error:
        raise unreachable(error, "Cannot list instances", "Retry the read.") from None
    if code != 200:
        raise rejected(code, rows)
    if not isinstance(rows, list):
        raise Unexpected("Expected an instance list")
    return dict(instances=rows, nextAfter=rows[-1]["id"] if len(rows) == limit else None)


def list_instances(args, deadline):
    return instances(Api(deadline), args.limit, args.after)


def auth_request(path, body, token=None, expected=200):
    origin = base_url("MINICLOUD_AUTH_URL", "http://127.0.0.1:7071")
    try:
        status, result = send(origin, "POST", path, body, token)
    except UNREACHABLE:
        status, result = 500, None
    if status >= 500 or (status == 200 and not isinstance(result, dict)):
        raise Failure(UNKNOWN, "unknown", "No confirmation from Auth",
                      "Check the account before repeating this operation.", outcomeUnknown=True)
    if status != expected:
        # Do not echo Auth responses that could include secret inputs.
        raise rejected(status, {})
    return result


def password(variable, prompt):
    value = os.environ.get(variable)
    if not value and sys.stdin.isatty():
        value = getpass.getpass(prompt)
    if not value:
        raise Failure(USAGE, "configuration", f"Missing {variable}", "Set it or use a terminal.")
    return value


def manage(args, deadline):
    api = Api(deadline)
    if args.command == "user-create":
        body = dict(accountId=api.account, userEmail=args.email,
                    password=password("MINICLOUD_NEW_PASSWORD", "New user's password: "))
    elif args.command == "transfer-ownership":
        body = dict(newOwnerUserId=args.user_id)
    elif args.command == "credential-invalidate":
        body = dict(credentialId=args.credential_id)
    else:
        body = dict(userId=args.user_id)
    result = auth_request(args.route, body, api.token, 204 if args.command == "credential-invalidate" else 200)
    return {key: result[key] for key in ("accountId", "userId", "email", "ownerId") if key in (result or {})}


def generate(args, deadline):
    email = os.environ.get("MINICLOUD_EMAIL")
    if not email:
        raise Failure(USAGE, "configuration", "Missing MINICLOUD_EMAIL", "Set your user email.")
    body = dict(email=email, password=password("MINICLOUD_PASSWORD", "MiniCloud password: "))
    try:
        output = open(args.output, "x", opener=lambda path, flags: os.open(path, flags, 0o600))
    except OSError:
        raise Failure(USAGE, "configuration", "Cannot create credential file", "Choose a new private path.") from None
    with output:
        result = auth_request("/credentials/generate", body)
        try:
            json.dump(dict(credentialId=result["credentialId"], secret=result["secret"]), output)
            output.flush()
            os.fsync(output.fileno())
        except (KeyError, OSError):
            raise Failure(UNKNOWN, "credential", "Could not save generated credential",
                          "Invalidate this credential before generating another.",
                          credentialId=result.get("credentialId"), outcomeUnknown=True) from None
    return dict(credentialId=result["credentialId"], accountId=result["accountId"])


def parser():
    root = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = root.add_subparsers(dest="command", required=True)
    for run, text in ((deploy, "create or resume a workload and wait until it is ready"),
                      (status, "show state, address and readiness"), (logs, "show process outcome and recent output"),
                      (stop, "stop and wait"), (start, "start and wait until ready"),
                      (delete, "delete; repeating it is safe")):
        command = commands.add_parser(run.__name__, help=text)
        command.set_defaults(run=run)
        if run is deploy:
            command.add_argument("workload", help="JSON body for POST /v1/instances, without clientToken")
            command.add_argument("--state", required=True, help="file that makes this deployment resumable")
        else:
            which = command.add_mutually_exclusive_group(required=True)
            which.add_argument("--state", help="state file written by deploy")
            which.add_argument("--id", help="exact instance ID, for example one shared by its owner")
        if run in (deploy, start):
            command.add_argument("--accept-running", action="store_true",
                                 help="succeed with ready=null if the image has no health check")
        if run is logs:
            command.add_argument("--tail", type=int, help="newest records, 1 to 1000")
            command.add_argument("--since", help="RFC 3339 UTC time")
        command.add_argument("--timeout", type=float, default=120, help="overall deadline in seconds")
    commands.add_parser("login", help="check user login or credential exchange").set_defaults(run=login)
    commands.add_parser("openapi", help="fetch the generated API specification").set_defaults(run=openapi)
    listing = commands.add_parser("list", help="list a page of visible instances")
    listing.set_defaults(run=list_instances)
    listing.add_argument("--after", help="previous page's nextAfter")
    listing.add_argument("--limit", type=int, default=100, help="page size, 1 to 100")
    credential = commands.add_parser("credential-generate", help="generate a service credential with user login")
    credential.set_defaults(run=generate)
    credential.add_argument("--output", required=True, help="new private JSON file")
    for name, route, field in (("user-create", "/users/create", "email"),
                               ("user-describe", "/users/describe", "user_id"),
                               ("user-delete", "/users/delete", "user_id"),
                               ("transfer-ownership", "/users/transfer-ownership", "user_id"),
                               ("credential-invalidate", "/credentials/invalidate", "credential_id")):
        command = commands.add_parser(name, help=f"POST {route} in the authenticated account")
        command.set_defaults(run=manage, route=route)
        command.add_argument(field)
    return root


def main():
    args = parser().parse_args()
    code = 0
    if getattr(args, "state", None):
        args.state = os.path.realpath(args.state)  # One file, one lock, also through a symbolic link.
    try:
        report = dict(ok=True, **args.run(args, time.monotonic() + getattr(args, "timeout", 15)))
    except Failure as failure:
        code, report = failure.code, failure.report
    except KeyboardInterrupt:
        code, report = UNKNOWN, dict(ok=False, error="interrupted", message="Interrupted", outcomeUnknown=True,
                                     recovery="Repeat the same command. The state file is still valid.")
    except Exception as error:  # The output contract holds for faults too. The text could quote a response.
        code, report = UNKNOWN, dict(ok=False, error="unexpected", message=f"Unexpected {type(error).__name__}",
                                     outcomeUnknown=True, recovery="Repeat the same command. Keep the state file.")
    report.update(command=args.command, at=datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"))
    print(json.dumps(report, indent=2))
    return code


if __name__ == "__main__":
    sys.exit(main())
