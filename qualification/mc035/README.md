# MC-035 · Cold-host evidence rehearsal

Use this offline checker to spot gaps before a human reviews a trial. It reads files only. It cannot authenticate an observation, inspect the host, assess redaction or decide release acceptance. It checks reported timing and image identity, plus the presence of eleven human-reviewed receipts.

MC-032 through MC-034 are done. The [release card](../../docs/tasks/MC-035-release-trial.md) awaits human scope approval. Use the [release plan](../../docs/release-0.1.md) and [customer requirements](../../docs/MiniCloud-customer-requirements-0.1-0.3.md) for the full gate. Leave unavailable steps open. Never substitute direct container or database operations for a missing customer command.

## Prepare the evidence directory

Run from this directory with Python 3.10+ on an evidence workstation. Keep the directory outside the repository. Use a new directory for each attempt. The checker expects trusted local files. Do not include account details, bearer or replay tokens, passwords, raw headers, environment dumps, private hostnames or unfiltered logs.

```sh
python3 -B -m unittest -v
umask 077
trial=$(mktemp -d)
python3 -B check.py --template > "$trial/trial.json"
python3 -B check.py --check "$trial"
```

The template intentionally returns `open` (exit 1). Exit 2 means invalid input or usage. Exit 0 means `ready_for_review` only. Fill in the template without adding keys. Save a nonempty redacted text receipt per row, named e.g. `C01-01.txt`. Record the exact redacted command, expected and observed result, exit code, relevant request IDs, timing, anomalies, manual interventions and any compatibility or schema changes. Set that row to `pass` only after examining all its evidence. Other values, including failed or skipped, remain open.

## Timed attempt after scope approval

1. Verify a fresh, isolated Linux x86-64 host with curl meets the [installer prerequisites](../../install/README.md). Record OS, resources, network, Docker version and artifact identity in C01-01, plus `platform` = `linux/amd64`. Confirm no layers, checkout, cached jar or metadata. Save successful `docker image ls --all --quiet --no-trunc` stdout as empty `before.txt`. Set `fresh_host` only after independent verification. Never purge a shared host.
2. On the evidence workstation preselect a public, stateless Atlas image with a meaningful HEALTHCHECK, HTTP build ID and startup log containing that ID. Record `build.expected`, path and container port. Save exact raw amd64 platform manifest bytes as `manifest.json`. Use its registry digest as `manifest_digest` and repository@sha256:digest as ATLAS_IMAGE. Verify platform and repository manually.
3. Start one monotonic clock before the first installation download. Fetch the trusted source and record its full commit as `revision`. From its root run the commands below individually. Use a clean shell, the approved ATLAS_IMAGE and a synthetic owner email in MINICLOUD_EMAIL. Enter that email at setup and use password prompts. Keep state (including replay token) and raw output private outside evidence.

```sh
umask 077
work=$(mktemp -d)
unset MINICLOUD_PASSWORD MINICLOUD_CREDENTIAL_ID MINICLOUD_CREDENTIAL_SECRET MINICLOUD_API_URL MINICLOUD_AUTH_URL
export MINICLOUD_EMAIL
python3 install/setup.py --allow-image "${ATLAS_IMAGE:?}"
cp client/example.json "$work/atlas.json"
# Edit image to the same pin, set fixture port and limits, omit hostPort and clientToken.
python3 client/minicloud.py deploy "$work/atlas.json" --state "$work/atlas.state"
python3 client/minicloud.py status --state "$work/atlas.state"
# Verify the loopback endpoint before using these values. Set ATLAS_PATH including leading slash.
curl --noproxy '*' --max-time 5 -fsS --write-out '\nHTTP %{http_code}\n' "http://127.0.0.1:${PORT:?}${ATLAS_PATH:?}"
python3 client/minicloud.py logs --state "$work/atlas.state" --tail 50
python3 client/minicloud.py delete --state "$work/atlas.state"
```

Record cumulative positive integer `elapsed_ms` through retries and cleanup. Preserve any failed step. Use a fresh host for another timed attempt.

- Mark `installed` at the Owner email prompt and `signed_in` after setup verifies the owner and protected list.
- Mark `launched` at independently observed create acknowledgment. The [client](../../client/README.md) writes the ID then polls. A state write gives only an upper bound. Leave the field open without acknowledgment timing. Record `pulls_ms` as [start, end] offsets for infrastructure during installation and application between sign-in and acknowledgment. Record individual transfers and method in receipts. Leave null without independent transfer boundaries.
- Mark `ready` at deploy success without `--accept-running`. Copy only the template's `deploy` fields from its JSON. Verify status agrees on ID, readiness and endpoint. Check the requested RepoDigests entry, container image and local `docker_image_id`. The checker matches the manifest config digest to that ID and `deploy.instance.imageDigest`.
- Require 127.0.0.1 and set PORT from `instance.assignedHostPort`. Record the printed status in `http_status`. Require exactly 200 and matching `build.http` for `http_verified`. For `log_verified`, extract `build.startup` from the matching `diagnostics.entries[].message` for this ID.
- Mark `deleted` after confirmed deletion by recorded ID. Verify the endpoint is gone, no managed container remains for it and loopback rebind succeeds. Stop at `port_released`, strictly below 900000 ms including pulls. Repeat delete separately to verify safe cleanup.


## Separate fault trials and eleven receipts

Keep fault injection and independent host inspection outside customer operations. Use the same candidate revision for the additional runs. After dropping the successful create response, restart the controller and repeat the identical deploy with the same account, API URL and pending state. Verify one ID, original endpoint, HTTP build, logs and cleanup. Use fresh state per failure case. Record client exits, diagnostics and recovery separately. The automated client trial injects faults and changes state, so exclude it from timed runs.

| Receipt | What the reviewer needs to see |
| --- | --- |
| C01-01 | Timed install evidence plus failed Docker, port, storage and metadata preflights, interrupted provisioning and safe reruns. |
| C01-02 | One first owner, rejected duplicate claim, authenticated access and preserved ownership after reinstall. |
| C01-03 | Actual platform manifest, config ID, pull events and second approved image. Distinguish blocked image from unreachable registry via MiniCloud. |
| C01-04 | Exact arguments, non-secret environment and effective CPU and RAM limits. Invalid settings rejected before launch. |
| C01-05 | Race identical requests, lose a response, restart the controller and move the tag on a separate approved tag fixture. Replay unchanged intent with the original token. Require one record, original build, container and endpoint. Vary each field separately and verify conflict without mutation. Check token separation across accounts. |
| C01-06 | Fixed and automatic loopback reachability, occupied port preserving the original listener, no orphan and release on delete. |
| C01-07 | Starting, healthy, unhealthy, missing health check and deliberately stopped outcomes. |
| C01-08 | Bounded stdout and stderr, timestamps, stopped and empty results. Distinguish an immediate exit from a failed pull. No content for describe-only or foreign accounts. |
| C01-09 | Stop and start by ID. Restart while running, deliberately stopped and deleting. Verify intended states, completed cleanup and an untouched unrelated fixture. |
| C01-10 | Restricted operator can inspect and restart only. Check lists and direct IDs, denied logs and deletion, second account isolation and next-request revocation. |
| C01-11 | Resumable customer script, structured errors, safe recovery and request IDs. Check nonzero exits on denial, timeout and launch failure, then repeat cleanup. |

Run `python3 -B check.py --check "$trial"` again. Review all receipts manually even when the file checks pass.

## Prior evidence

[#80](https://github.com/jc121F1/MiniCloud/pull/80) measured 2.803 s for create including a BusyBox pull on a prepared host. [#82](https://github.com/jc121F1/MiniCloud/pull/82) recovered one cached Alpine instance across four replays. [#86](https://github.com/jc121F1/MiniCloud/pull/86) added diagnostics and [#87](https://github.com/jc121F1/MiniCloud/pull/87) exercised the client. [#88](https://github.com/jc121F1/MiniCloud/pull/88) records the 29/29 live checks. Cold installation and independent pull timing remain open.
