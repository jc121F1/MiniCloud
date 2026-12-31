"""Opt-in MC-018 smoke test. Requires an isolated, empty account and a pinned workload."""
import contextlib
import io
import json
import os
from pathlib import Path
import re
import sys
import tempfile
import threading
import time
from unittest.mock import patch
from urllib.parse import urlsplit

from playwright.sync_api import sync_playwright

from serve import Console, mc


def cli(*args):
    output = io.StringIO()
    with patch.object(sys, "argv", ["minicloud", *map(str, args)]), contextlib.redirect_stdout(output):
        code = mc.main()
    if code:
        raise RuntimeError(f"CLI {args[0]} failed ({code})")
    return json.loads(output.getvalue())


def browser(api, workload):
    with Console(api) as server, sync_playwright() as playwright:
        threading.Thread(target=server.serve_forever, daemon=True).start()
        try:
            chrome = playwright.chromium.launch(executable_path="/usr/bin/chromium",
                                                env={k: v for k, v in os.environ.items() if not k.startswith("MINICLOUD_")})
            page = chrome.new_page()
            origin = "http://" + server.authority
            page.route("**/*", lambda r: r.continue_() if r.request.url.startswith(origin + "/") else r.abort())
            page.goto(origin)
            page.get_by_label("Terminal access code").fill(server.key)
            page.get_by_text("Open", exact=True).click()
            page.locator("textarea").fill(json.dumps(workload))
            page.get_by_text("Create", exact=True).click(timeout=120000)
            created = json.loads(page.locator("pre").inner_text())
            iid = created["id"]
            if created["name"] != workload["name"] or not re.fullmatch("i-[A-Za-z0-9_-]+", iid):
                raise RuntimeError("Unexpected create response")
            row = page.locator(f'form:has(input[name="instance"][value="{iid}"])')

            def wait_for(state):
                for _ in range(60):
                    if state in row.inner_text().split():
                        return
                    time.sleep(1)
                    page.get_by_text("Refresh", exact=True).click()
                raise RuntimeError("Timeout waiting for " + state)

            wait_for("RUNNING")
            row.get_by_text("Inspect").click()
            if json.loads(page.locator("pre").inner_text())["id"] != iid:
                raise RuntimeError("Inspected wrong instance")
            row.get_by_text("Stop").click()
            wait_for("STOPPED")
            row.get_by_text("Start").click()
            wait_for("RUNNING")
            row.get_by_label("Confirm delete").check()
            row.get_by_text("Delete", exact=True).click()
            page.get_by_text("Deleted", exact=True).wait_for()
            page.get_by_text("No instances on this page.").wait_for()
            chrome.close()
        finally:
            server.shutdown()


def trial(path):
    for variable in ("MINICLOUD_API_URL", "MINICLOUD_AUTH_URL"):
        if urlsplit(mc.base_url(variable, "http://127.0.0.1")).hostname != "127.0.0.1":
            raise RuntimeError("Trial requires IPv4 loopback")
    workload = mc.load_spec(path)
    api = mc.Api(time.monotonic() + 600)
    spec = cli("openapi")["spec"]
    observed = set()
    send = mc.send

    def record(base, method, route, *args, **kwargs):
        status, result = send(base, method, route, *args, **kwargs)
        template = re.sub(r"/i-[A-Za-z0-9_-]+", "/{instanceId}", route.split("?")[0])
        if 200 <= status < 300:
            observed.add((template, method.lower(), str(status)))
        return status, result

    with patch.object(mc, "send", record), tempfile.TemporaryDirectory() as directory:
        state = Path(directory) / "trial.state"
        cli("login")
        if cli("list")["instances"]:
            raise RuntimeError("Use a new empty trial account")
        try:
            cli("deploy", path, "--state", state, "--accept-running")
            for action in ("status", "logs", "stop"):
                cli(action, "--state", state)
            cli("start", "--state", state, "--accept-running")
        finally:
            if state.exists() and mc.load_state(state)["phase"] == "created":
                cli("delete", "--state", state)
        if cli("list")["instances"]:
            raise RuntimeError("CLI cleanup incomplete")
        print("CLI journey passed")
        browser(api, workload)
        print("Console journey passed")

    for route, method, status in sorted(observed):
        if status not in spec["paths"][route][method]["responses"]:
            raise RuntimeError(f"OpenAPI mismatch: {method} {route} {status}")
        print(method.upper(), route, status)
    base = "/v1/instances"
    resource = base + "/{instanceId}"
    required = {(base, "get"), (base, "post"), (resource, "get"), (resource, "delete"),
                (resource + "/diagnostics", "get"), (resource + "/start", "post"), (resource + "/stop", "post")}
    if not required <= {(route, method) for route, method, _ in observed}:
        raise RuntimeError("Untested instance operations")


if __name__ == "__main__":
    trial(sys.argv[1])
