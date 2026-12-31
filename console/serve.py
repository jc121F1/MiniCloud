#!/usr/bin/env python3
"""Single-operator, loopback-only MiniCloud instance console."""
from html import escape
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
from pathlib import Path
import re
import secrets
import sys
from urllib.parse import parse_qs
import uuid

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "client"))
import minicloud as mc


def form(key, controls):
    return f'<form method="post"><input type="hidden" name="key" value="{key}">{controls}</form>'


def page(api, key, fields):
    action = fields.get("action", "list")
    token = fields.get("token", uuid.uuid4().hex)
    workload = fields.get("workload", "")
    if not re.fullmatch("[a-f0-9]{32}", token):
        raise ValueError
    if action not in ("list", "create") and not re.fullmatch("i-[A-Za-z0-9_-]+", fields.get("instance", "")):
        raise ValueError
    output = ""
    if action != "list":
        try:
            if action == "create":
                spec = mc.validate_spec(json.loads(workload))
                status, result = api.call("POST", body=dict(spec, clientToken=token), limit=90)
                if status == 200:
                    workload, token = "", uuid.uuid4().hex
            else:
                instance = fields["instance"]
                if action == "delete" and fields.get("confirm") != "yes":
                    raise mc.Failure(2, "confirmation", "Tick Confirm delete first.", "")
                method, suffix = {"start": ("POST", "/start"), "stop": ("POST", "/stop"),
                                  "delete": ("DELETE", ""), "inspect": ("GET", "")}[action]
                status, result = api.call(method, "/" + instance + suffix)
            if status not in (200, 202, 204):
                raise mc.rejected(status, result)
            message = {200: "Instance details", 202: "Accepted. Refresh to check progress.", 204: "Deleted"}[status]
            output = f"<h2>{message}</h2>"
            if result:
                output += "<pre>" + escape(json.dumps(result, indent=2)) + "</pre>"
        except mc.Failure as error:
            output = f"<p>{escape(str(error))} {escape(str(error.report['recovery']))}</p>"
        except json.JSONDecodeError:
            output = "<p>Enter valid workload JSON.</p>"
        except mc.UNREACHABLE:
            output = "<p>Outcome unknown. Check the list and retry the same form.</p>"

    output += "<h2>Instances</h2>" + form(key, "<button>Refresh</button>")
    try:
        listing = mc.instances(api, 25, fields.get("after"))
        for row in listing["instances"]:
            iid = escape(row["id"])
            output += form(key, f"""
                <input type="hidden" name="instance" value="{iid}">
                <strong>{escape(row['name'])}</strong> · {iid} · {escape(row['state'])}
                <button name="action" value="inspect">Inspect</button>
                <button name="action" value="start">Start</button>
                <button name="action" value="stop">Stop</button>
                <label><input type="checkbox" name="confirm" value="yes">Confirm delete</label>
                <button name="action" value="delete">Delete</button>""")
        if not listing["instances"]:
            output += "<p>No instances on this page.</p>"
        if listing["nextAfter"]:
            output += form(key, f'<input type="hidden" name="after" value="{escape(listing["nextAfter"])}">'
                                '<button>Next page</button>')
    except mc.Failure as error:
        output += f"<p>List unavailable. {escape(str(error))}</p>"
    return output + "<h2>Create instance</h2>" + form(key, f"""
        <input type="hidden" name="token" value="{token}">
        <label>Paste a workload with an approved digest, without secrets or clientToken.<br>
        <textarea required name="workload" rows="9" cols="68">{escape(workload)}</textarea></label><br>
        <button name="action" value="create">Create</button>""")


class Handler(BaseHTTPRequestHandler):
    def setup(self):
        super().setup()
        self.connection.settimeout(10)

    def log_message(self, *_):
        pass

    def reply(self, body, status=200):
        content = ("""<!doctype html><meta charset="utf-8"><title>MiniCloud</title>
            <style>body{font:16px system-ui;max-width:65rem;margin:3rem auto;padding:1rem;color:#183045}
            form,pre{background:#f0f5f8;padding:1rem;overflow:auto}button{padding:.5rem;margin:.3rem}
            textarea{max-width:95%}</style><h1>MiniCloud</h1>""" + body).encode()
        self.send_response(status)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(len(content)))
        self.send_header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; "
                         "frame-ancestors 'none'; form-action 'self'; base-uri 'none'")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Referrer-Policy", "same-origin")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.end_headers()
        self.wfile.write(content)

    def local(self):
        return self.path == "/" and self.headers.get_all("Host") == [self.server.authority]

    def do_GET(self):
        if not self.local():
            return self.reply("Forbidden", 403)
        self.reply('<form method="post"><label>Terminal access code '
                   '<input name="key" type="password" autocomplete="off" required></label><button>Open</button></form>')

    def do_POST(self):
        if not self.local() or self.headers.get_all("Origin") != ["http://" + self.server.authority]:
            return self.reply("Forbidden", 403)
        try:
            size = int(self.headers["Content-Length"])
            if not 0 < size <= 65536 or self.headers.get_content_type() != "application/x-www-form-urlencoded":
                raise ValueError
            values = parse_qs(self.rfile.read(size).decode(), strict_parsing=True, max_num_fields=6)
            fields = {field: value for field, (value,) in values.items()}
            if not secrets.compare_digest(fields.get("key", "").encode(), self.server.key.encode()):
                return self.reply("Forbidden", 403)
            result = page(self.server.api, self.server.key, fields)
        except (KeyError, TypeError, ValueError):
            return self.reply("Invalid request or response. Check the list before retrying.", 400)
        self.reply(result)


class Console(ThreadingHTTPServer):
    def __init__(self, api):
        super().__init__(("127.0.0.1", 0), Handler)
        self.api = api
        self.key = secrets.token_urlsafe(32)
        self.authority = f"127.0.0.1:{self.server_port}"


if __name__ == "__main__":
    if not sys.stderr.isatty():
        sys.exit("Use a private terminal for the access code.")
    try:
        with Console(mc.Api(float("inf"))) as server:
            print(f"http://{server.authority}/   Access code: {server.key}", file=sys.stderr)
            server.serve_forever()
    except mc.Failure as failure:
        sys.exit(str(failure))
    except KeyboardInterrupt:
        pass
