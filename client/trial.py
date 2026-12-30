#!/usr/bin/env python3
"""End-to-end check of the installer and client. Use only on a disposable Docker host with synthetic accounts.

Host Docker commands inject faults and inspect results. Every customer step uses client/minicloud.py.
This is not the timed MC-035 trial. Run as: MINICLOUD_DISPOSABLE_HOST=yes python3 -B client/trial.py
"""
import concurrent.futures
import http.client
import json
import os
from pathlib import Path
import re
import socket
import socketserver
import subprocess
import sys
import tempfile
import threading
import time
import uuid

ROOT = Path(__file__).resolve().parents[1]
REGISTRY = "localhost:5000"
OWNER, OPERATOR, FOREIGN = (f"{name}@example.invalid" for name in ("owner", "operator", "foreign"))
PASSWORD = "synthetic-trial-only"
FIXTURE = """FROM busybox:1.37
LABEL trial={build}
RUN mkdir /www
{health}
CMD ["/bin/sh", "-c", "echo fixture {build} $BUILD_NAME; echo {build}-$BUILD_NAME > /www/index.html; \
echo ready >&2; exec httpd -f -p 8080 -h /www"]
"""
HEALTH = "HEALTHCHECK --interval=1s --timeout=2s --retries=3 CMD wget -qO- http://127.0.0.1:8080/"


def docker(*args, stdin=None):
    return subprocess.run(["docker", *args], check=True, text=True, input=stdin, stdout=subprocess.PIPE).stdout.strip()


def check(name, condition, evidence=""):
    print(json.dumps(dict(check=name, ok=bool(condition), evidence=evidence)), flush=True)
    if not condition:
        sys.exit(1)


def api(port, method, path, body=None, token=None):
    conn = http.client.HTTPConnection("127.0.0.1", port, timeout=90)
    headers = {"Content-Type": "application/json", **({"Authorization": "Bearer " + token} if token else {})}
    conn.request(method, path, json.dumps(body) if body is not None else None, headers)
    response = conn.getresponse()
    content = response.read()
    conn.close()
    return response.status, json.loads(content) if content else None


def login(email):
    for _ in range(20):
        status, session = api(7071, "POST", "/users/login", dict(email=email, password=PASSWORD))
        if status == 200:
            return session
        time.sleep(0.5)
    raise SystemExit(f"Login failed for {email}")


def client(*args, email=OWNER, url=None):
    env = dict(os.environ, MINICLOUD_EMAIL=email, MINICLOUD_PASSWORD=PASSWORD)
    if url:
        env["MINICLOUD_API_URL"] = url
    done = subprocess.run([sys.executable, "-B", str(ROOT / "client/minicloud.py"), *map(str, args)],
                          env=env, text=True, stdout=subprocess.PIPE)
    return done.returncode, json.loads(done.stdout)


def fixture(build, health=HEALTH, tag=None):
    reference = f"{REGISTRY}/{tag or build}"
    docker("build", "-q", "-t", reference, "-", stdin=FIXTURE.format(build=build, health=health))
    docker("push", "-q", reference)
    digest = docker("image", "inspect", "--format", "{{index .RepoDigests 0}}", reference)
    return reference, digest


def containers():
    return docker("ps", "-aq", "--no-trunc", "--filter", "label=minicloud.instance-id").splitlines()


def fetch(instance):
    conn = http.client.HTTPConnection(instance["hostAddress"], instance["assignedHostPort"], timeout=5)
    conn.request("GET", "/")
    return conn.getresponse().read().decode().strip()


def port_free(port):
    with socket.socket() as probe:
        probe.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        return probe.connect_ex(("127.0.0.1", port)) != 0


class LossyProxy(socketserver.ThreadingTCPServer):
    """Forwards one create request, waits for its complete answer and discards it."""
    allow_reuse_address = daemon_threads = True
    dropped = 0

    class Handler(socketserver.BaseRequestHandler):
        def handle(self):
            request = b""
            while b"\r\n\r\n" not in request:
                request += self.request.recv(65536)
            head, body = request.split(b"\r\n\r\n", 1)
            size = re.search(rb"content-length: (\d+)", head, re.I)
            while size and len(body) < int(size[1]):
                body += self.request.recv(65536)
            with socket.create_connection(("127.0.0.1", 7070)) as upstream:
                upstream.sendall(head + b"\r\nConnection: close\r\n\r\n" + body)
                answer = b""
                while part := upstream.recv(65536):
                    answer += part
            if head.startswith(b"POST /v1/instances HTTP") and not self.server.dropped:
                self.server.dropped = int(answer.split()[1])
                return
            self.request.sendall(answer)

    def __init__(self):
        super().__init__(("127.0.0.1", 0), self.Handler)
        threading.Thread(target=self.serve_forever, daemon=True).start()
        self.url = f"http://127.0.0.1:{self.server_address[1]}"


def install(*images):
    done = subprocess.run([sys.executable, "-B", str(ROOT / "install/setup.py"),
                           *(part for image in images for part in ("--allow-image", image))],
                          input=f"{OWNER}\n{PASSWORD}\n", text=True, stdout=subprocess.PIPE)
    check("install", done.returncode == 0, done.stdout.strip().splitlines()[-1:])


def restart_control(**environment):
    if environment:
        home = Path.home() / ".local/share/minicloud-dev"
        project = json.loads((home / "installation.json").read_text())["project"]
        subprocess.run(["docker", "compose", "--env-file", "/dev/null", "-p", project, "-f",
                        str(ROOT / "install/compose.yaml"), "up", "-d", "--wait"], check=True,
                       stderr=subprocess.DEVNULL,
                       env=dict(os.environ, MC_HOME=str(home), MC_UID=str(os.getuid()), **environment))
    else:
        docker("restart", "minicloud-dev-control")
    for _ in range(60):
        try:
            if api(7070, "GET", "/v1/instances")[0] == 401:
                return
        except (OSError, http.client.HTTPException):
            pass
        time.sleep(0.5)
    raise SystemExit("Control plane did not return")


def main():
    if os.environ.get("MINICLOUD_DISPOSABLE_HOST") != "yes":
        sys.exit("Set MINICLOUD_DISPOSABLE_HOST=yes on a host that holds nothing of value.")
    if not docker("ps", "-aq", "--filter", "name=^trial-registry$"):
        docker("run", "-d", "--name", "trial-registry", "-p", "127.0.0.1:5000:5000", "registry:2")
        docker("run", "-d", "--name", "trial-unrelated", "busybox:1.37", "sleep", "infinity")
    unrelated = docker("inspect", "--format", "{{.Id}} {{.State.StartedAt}}", "trial-unrelated")
    time.sleep(1)
    _, good = fixture("one")
    _, unchecked = fixture("nohealth", health="")
    absent = f"{REGISTRY}/absent@sha256:{'0' * 64}"
    install(good, unchecked, absent)
    session = login(OWNER)
    token, account = session["token"], session["accountId"]
    work = Path(tempfile.mkdtemp())

    def workload(name, **changes):
        path = work / f"{name}.json"
        path.write_text(json.dumps({**dict(name=f"{name}-{uuid.uuid4().hex[:8]}", image=good, cpu=1, memory=32,
                                           env={"BUILD_NAME": name}, containerPort=8080), **changes}))
        return path, "--state", work / f"{name}.state"

    # Journey through a connection that loses the create response, then a controller restart.
    docker("image", "rm", "-f", good, f"{REGISTRY}/one")
    before = containers()
    proxy, app = LossyProxy(), workload("app")
    code, report = client("deploy", *app, "--timeout", "0", url=proxy.url)
    for _ in range(120):
        if proxy.dropped:
            break
        time.sleep(0.5)
    state = json.loads(app[2].read_text())
    check("an unanswered create stays unresolved", (code, report["outcomeUnknown"], proxy.dropped, state["phase"],
                                                   state["instanceId"]) == (6, True, 200, "pending", None), report)
    app[2].write_text(json.dumps(dict(state, api="http://127.0.0.1:7070")))
    restart_control()
    code, report = client("deploy", *app)
    instance = report.get("instance", {})
    check("repeating it after a restart recovers the one instance", code == 0 and report["ready"]
          and len(containers()) == len(before) + 1, report)
    check("endpoint serves the expected build", fetch(instance) == "one-app", fetch(instance))
    restart_control()
    code, again = client("deploy", *app)
    check("rerun after a restart keeps the instance and endpoint", code == 0 and len(containers()) == len(before) + 1
          and (again["instanceId"], again["instance"]["assignedHostPort"])
          == (report["instanceId"], instance["assignedHostPort"]), again["instanceId"])
    code, output = client("logs", *app[1:])
    entries = output["diagnostics"]["entries"]
    check("logs return both streams", code == 0 and {("stdout", "fixture one app"), ("stderr", "ready")}
          <= {(entry["stream"], entry["message"]) for entry in entries}, entries)

    # MC-033 through the client, with a persisted member and a second account.
    for email, extra, caller in ((OPERATOR, dict(accountId=account), token), (FOREIGN, {}, None)):
        api(7071, "POST", "/users/create", dict(userEmail=email, password=PASSWORD, **extra), caller)
    member = login(OPERATOR)
    login(FOREIGN)
    target = ("--id", report["instanceId"])
    check("no grant, no access", client("status", *target, email=OPERATOR)[0] == 3)
    resource = f"mc:instance:{account}:"
    _, policy = api(7072, "POST", "/policies/create", dict(document=dict(version=1, statements=[
        dict(effect="ALLOW", actions=["instance:List"], resources=[f"{resource}account/{account}"]),
        dict(effect="ALLOW", actions=["instance:Describe", "instance:Start", "instance:Stop"],
             resources=[f"{resource}instance/{report['instanceId']}"])])), token)
    principal = dict(accountId=account, subjectId=member["subjectId"], subjectType="USER")
    api(7072, "POST", "/policies/attach", dict(policyId=policy["policyId"], expectedRevision=1, principal=principal), token)
    codes = {verb: client(verb, *target, email=OPERATOR)[0] for verb in ("status", "stop", "start", "logs", "delete")}
    check("operator can inspect and restart only", codes == dict(status=0, stop=0, start=0, logs=3, delete=3), codes)
    codes = {verb: client(verb, *target, email=FOREIGN)[0] for verb in ("status", "logs", "stop", "delete")}
    check("second account is denied", set(codes.values()) == {3}, codes)
    path = "/v1/instances/" + report["instanceId"]
    allowed = api(7070, "GET", path, token=member["token"])[0]
    api(7072, "POST", "/policies/detach", dict(policyId=policy["policyId"], principal=principal), token)
    revoked = api(7070, "GET", path, token=member["token"])
    check("revocation applies to the next request of the same session", (allowed, revoked[0]) == (200, 403), revoked[1])

    # Failures that a customer must tell apart without host access. Independent, so run them together.
    before = containers()

    def refused(name, **changes):
        args = workload(name, **changes)
        code, answer = client("deploy", *args)
        fields = [field["code"] for field in answer["fields"]]
        return (code, answer["error"], fields, bool(answer["requestId"]), client("delete", *args[1:])[0])

    def stopped(name, **changes):
        args = workload(name, **changes)
        code, answer = client("deploy", *args)
        found = answer.get("diagnostics", {})
        return code, found.get("outcome"), found.get("exitCode"), client("delete", *args[1:])[0]

    def unready(name, *steps, **changes):
        args = workload(name, **changes)
        codes = []
        for step in steps:
            code, answer = client("deploy", *args, *step)
            codes += [code, answer.get("error")]
        return (*codes, client("delete", *args[1:])[0])

    exits = dict(command="/bin/sh", args=["-c", "echo last words >&2; exit 17"])
    broken = dict(command="/no/such/executable")
    cases = {
        "blocked": (refused, (), dict(image=good[:-1] + ("0" if good[-1] != "0" else "1")),
                    (7, "rejected", ["not_allowed"], True, 0)),
        "unavailable": (refused, (), dict(image=absent), (7, "rejected", ["unavailable"], True, 0)),
        "busy": (refused, (), dict(hostPort=instance["assignedHostPort"]), (7, "rejected", [], True, 0)),
        "exits": (stopped, (), dict(exits, containerPort=None), (4, "EXITED", 17, 0)),
        "exits-published": (stopped, (), exits, (4, "EXITED", 17, 0)),
        "broken": (stopped, (), dict(broken, containerPort=None), (4, "START_FAILED", 127, 0)),
        "broken-published": (stopped, (), broken, (4, "START_FAILED", 127, 0)),
        "unhealthy": (unready, (("--timeout", "8"),), dict(command="/bin/sleep", args=["60"]), (5, "timeout", 0)),
        "unchecked": (unready, ((), ("--accept-running",)), dict(image=unchecked), (5, "readiness_unknown", 0, None, 0)),
    }
    with concurrent.futures.ThreadPoolExecutor(5) as pool:
        running = {name: pool.submit(run, name, *steps, **changes) for name, (run, steps, changes, _) in cases.items()}
        results = {name: future.result() for name, future in running.items()}
    for name, result in results.items():
        check(f"failure case {name}", result == cases[name][3], result)
    check("failure cases leave no container", containers() == before)

    # MC-032: one run with a moved tag, a lost response, a restart, racing replays and a published endpoint.
    tag, _ = fixture("first", tag="moving:v1")
    restart_control(MC_ALLOWED_IMAGES=f"jc121f1/alpine,{good},{tag}")
    launch = dict(name="moving-" + uuid.uuid4().hex[:8], image=tag, cpu=1, memory=32, env={"BUILD_NAME": "tag"},
                  containerPort=8080, clientToken=uuid.uuid4().hex)
    before = len(containers())
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        first = list(pool.map(lambda _: api(7070, "POST", "/v1/instances", launch, token)[0], range(8)))
    check("racing first creates make one container", first == [200] * 8 and len(containers()) == before + 1, first)
    fixture("second", tag="moving:v1")
    restart_control()
    with concurrent.futures.ThreadPoolExecutor(8) as pool:
        replays = list(pool.map(lambda _: api(7070, "POST", "/v1/instances", launch, token), range(8)))
    identities = {(status, row["id"], row["imageDigest"], row["assignedHostPort"]) for status, row in replays}
    time.sleep(1)
    check("racing replays keep the original build and endpoint", len(identities) == 1 and replays[0][0] == 200
          and len(containers()) == before + 1 and fetch(replays[0][1]) == "first-tag", list(identities))
    changes = dict(name="other", image=good, cpu=2, memory=64, env={"BUILD_NAME": "x"}, containerPort=8081,
                   hostPort=18080, command="/bin/true", args=["x"])
    conflicts = {key: api(7070, "POST", "/v1/instances", {**launch, key: value}, token)[0] for key, value in changes.items()}
    check("each changed field conflicts", set(conflicts.values()) == {409} and len(containers()) == before + 1, conflicts)

    # Deliberate stop, restart and repeatable cleanup.
    check("stop", client("stop", *app[1:])[0] == 0)
    restart_control()
    code, answer = client("status", *app[1:])
    check("a deliberate stop survives a restart", (code, answer["instance"]["state"]) == (0, "STOPPED"))
    check("start restores the same endpoint", client("start", *app[1:])[0] == 0 and fetch(instance) == "one-app")
    api(7070, "DELETE", "/v1/instances/" + replays[0][1]["id"], token=token)
    first, second = client("delete", *app[1:]), client("delete", *app[1:])
    check("delete repeats safely and releases the port", (first[0], second[0]) == (0, 0)
          and port_free(instance["assignedHostPort"]) and containers() == [], [first[1], second[1]])
    check("unrelated container untouched",
          docker("inspect", "--format", "{{.Id}} {{.State.StartedAt}}", "trial-unrelated") == unrelated, unrelated)
    control = subprocess.run(["docker", "logs", "minicloud-dev-control"], text=True, capture_output=True)
    text = control.stdout + control.stderr
    check("platform logs hold no credentials or workload output",
          not any(value in text for value in (PASSWORD, token, member["token"], launch["clientToken"], "last words")))


if __name__ == "__main__":
    main()
