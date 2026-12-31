# Command-line client

`minicloud.py` deploys, inspects and removes one pinned-image workload through the documented v1 API. It needs Python 3.10+ on the Linux host that runs MiniCloud and has nothing to install. Set the host up first with the [install guide](../install/README.md).

## Approve an image and sign in

The operator approves each image by registry digest. Setup remembers approvals. Workloads keep running while the control plane restarts.

```sh
docker buildx imagetools inspect registry.example/hello:v1   # prints the digest
python3 install/setup.py --allow-image registry.example/hello@sha256:<digest>
```

The image must be public or already present on the host. Give it a `HEALTHCHECK` so that MiniCloud can tell a ready application from a running process.

The client signs in for each command and keeps the session in memory. Set `MINICLOUD_EMAIL` and enter the password when asked. For unattended use, set `MINICLOUD_PASSWORD`, or set `MINICLOUD_CREDENTIAL_ID` and `MINICLOUD_CREDENTIAL_SECRET` for a credential from `/credentials/generate`. `MINICLOUD_API_URL` and `MINICLOUD_AUTH_URL` change the default loopback addresses. Plain HTTP is accepted for loopback only.

## Deploy, inspect and clean up

Copy [example.json](example.json), set your image and settings, then run

```sh
export MINICLOUD_EMAIL=you@example.com
python3 client/minicloud.py deploy hello.json --state hello.state
python3 client/minicloud.py status --state hello.state
python3 client/minicloud.py logs --state hello.state --tail 50
python3 client/minicloud.py stop --state hello.state
python3 client/minicloud.py start --state hello.state
python3 client/minicloud.py delete --state hello.state
```

The workload file is the body of `POST /v1/instances` without `clientToken`. Its environment values are stored and shown in clear text, so keep secrets out. `deploy` prints `hostAddress` and `assignedHostPort` once the application is ready. Use `--id i-...` in place of `--state` for an instance someone shared with you. `--timeout` sets the overall deadline, 120 seconds by default. A request already due gets at least one second.

If the image has no health check, `deploy` and `start` exit 5. Test the application yourself and repeat with `--accept-running`, which reports `"ready": null`.

## Output and exit codes

Every command prints one JSON object with `ok`. Failures add `error`, `message`, `recovery`, `outcomeUnknown` and, where the API answered, `requestId`. Usage mistakes are the exception. They print help to stderr.

| Exit | Meaning | What to do |
|---|---|---|
| 0 | Done | |
| 2 | Wrong usage, configuration or state file | Correct it. Nothing was requested. |
| 3 | Signed out or denied | Check credentials, or ask the account owner for access. |
| 4 | The workload stopped or never started | Read `diagnostics` in the output, then delete and deploy a corrected workload. |
| 5 | Not ready or not settled before the deadline | Repeat to keep waiting, or read the logs. |
| 6 | Service unreachable, outcome unknown or state not saved | Follow `recovery`, then repeat the same command. |
| 7 | Request rejected | Follow `fields` and `recovery`. |

## Interruption and retries

`deploy` saves a random replay token before it sends anything and the instance ID as soon as it has one. After a lost response, a crash or a control plane restart, repeat the same command. It returns the original instance and never creates a second one.

- Use the same account throughout. Another account is refused, because it could not see the original instance.
- Keep the state file until you have deleted the instance. It holds no credentials.
- A changed workload file is refused while its instance exists. Delete first, or use another state file.
- `delete` refuses to guess while a create is unconfirmed. Repeat `deploy` to learn the ID, then delete.
- `delete --state` targets one exact ID and can be repeated. With `--id`, an instance that is already gone exits 7, because the ID might be a typing mistake. A later `deploy` with that state file starts afresh.

## Let someone else restart an instance

The account owner can grant inspection and restart of one instance without logs or deletion. Replace the IDs, then send the document to `POST /policies/create` on port 7072 and attach the returned policy to the user with `POST /policies/attach`.

```json
{"document": {"version": 1, "statements": [
  {"effect": "ALLOW", "actions": ["instance:List"], "resources": ["mc:instance:ACCOUNT:account/ACCOUNT"]},
  {"effect": "ALLOW", "actions": ["instance:Describe", "instance:Start", "instance:Stop"],
   "resources": ["mc:instance:ACCOUNT:instance/INSTANCE"]}]}}
```

```json
{"policyId": "POLICY", "expectedRevision": 1,
 "principal": {"accountId": "ACCOUNT", "subjectId": "USER", "subjectType": "USER"}}
```

The operator then uses `status`, `stop` and `start` with `--id`. Detaching the policy blocks their next request, even in an open session.

## Tests

`python3 -B client/test_minicloud.py` runs offline. `client/trial.py` installs MiniCloud and exercises this client with real containers and injected faults. Run it only on a disposable Docker host. It is not the timed MC-035 release trial.
