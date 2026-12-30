# MC-035 · Cold-host evidence rehearsal

Use this offline checker to spot gaps before a human reviews a trial. It reads files only. It cannot authenticate an observation, inspect the host, assess redaction or decide release acceptance. It checks reported timing and image identity, plus the presence of eleven human-reviewed receipts.

The [release card](../../docs/tasks/MC-035-release-trial.md) requires MC-032, MC-033 and MC-034 to be done before the actual trial. Use the [release plan](../../docs/release-0.1.md) and [customer requirements](../../docs/MiniCloud-customer-requirements-0.1-0.3.md) for the full gate. Leave unavailable steps open. Never substitute direct container or database operations for a missing customer command.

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

## Timed attempt

1. Reserve an isolated disposable Linux Docker host. Record the 40-character source commit in `revision`, the actual platform such as `linux/amd64` in `platform`, and OS, architecture, resources, Docker version, network conditions and installation artifact identity in C01-01. Use a newly provisioned host without cached layers, preloaded installation files or a pre-existing store. Check successful execution of `docker image ls --all --quiet --no-trunc` and save its exact stdout as `before.txt`. An empty file alone cannot prove freshness. Set `fresh_host` to true only after independent verification. Never purge a shared host.
2. Start one external monotonic stopwatch immediately before the first installation download. Record positive cumulative integer milliseconds from this origin in `elapsed_ms`. Keep it running through retries and cleanup. Record start and finish offsets as `[start_ms, end_ms]` for infrastructure downloads within installation and the application pull after sign-in through create acknowledgment in `pulls_ms`. Include individual pull durations and observation method in the receipts if there are multiple downloads. Observe transfer boundaries independently. Leave an interval null if only a create duration or completion event is available.
3. Follow the accepted MC-027 installer without a host JDK or manual database setup. Mark `installed` at confirmed availability. Claim the first owner through MC-028, sign in and mark `signed_in`. Use synthetic identities. For routine operations use only the documented customer workflow and deadlines from MC-034.
4. Launch the approved, platform-pinned Atlas HTTP fixture with a build ID, meaningful health probe and startup marker, using an automatic loopback port. Record `launched` when create is acknowledged. Save the exact raw platform manifest bytes as `manifest.json`, without pretty printing. Set `manifest_digest` to the requested registry digest and `docker_image_id` to the independently observed local image ID. Set `api_image_digest` from v1 describe. All are `sha256:` plus 64 lowercase hex digits. Confirm the requested repository and digest in the pulled image's RepoDigests and the same image ID on the container. The checker compares the raw bytes to the registry digest and the manifest config digest to both observed IDs. Verify platform and repository manually.
5. Wait for application readiness, confirm the reported address is 127.0.0.1 and the port belongs to this instance. Read the endpoint over HTTP and compare its build ID with the expected build before marking `http_verified`. Retrieve the matching startup marker through MiniCloud and mark `log_verified`. A running process alone cannot establish readiness.
6. Delete by returned ID. Confirm disappearance and mark `deleted`. Independently confirm the endpoint is gone, the port can be rebound on loopback and no managed container remains. Mark `port_released` and stop the clock. Require strictly less than 900000 ms including all pulls. Preserve failures in the original attempt. Use a fresh host for a new timed run.

## Separate fault trials and eleven receipts

Keep fault injection and independent host inspection outside customer operations. Use the same candidate revision for the additional runs. Record them separately from the timed path in the relevant receipts.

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

## Historical measurements and limits

[PR #80](https://github.com/jc121F1/MiniCloud/pull/80) exercised an uncached Linux amd64 BusyBox pull on a prepared host. The registry pin was `docker.io/library/busybox@sha256:aa0fa572d0630601cc88d8f42cd617c4703cef2448bef4a1dbfdcd7c64c39e8a`. The Docker image ID was `sha256:6829467b9c16a1c6e24da47133fdfd63f0a297a39d39e3d642c3454b2d03ceb2`. Create including pull took 2.803 seconds. The packaged trial took 23.141 seconds. It verified HTTP build identity, stop, start and port release. Pull-only time and a cold install remain unmeasured.

[PR #82](https://github.com/jc121F1/MiniCloud/pull/82) discarded the successful response body, restarted the controller and recovered one cached Alpine container and endpoint across four concurrent replays. It distinguished image failures, port conflict and immediate exit. Tag movement during recovery, installation and customer log access remain outside that run. Keep these historical runs separate from new evidence.
