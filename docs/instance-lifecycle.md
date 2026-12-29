# Instance lifecycle reliability

Status: the user confirmed the revision guards, follow-up fix, and deletion-reservation checkpoint below passed tests and quality checks.

Instance persistence uses an internal revision to reject stale updates and deletes. Rows without a revision remain readable and acquire revision 1 on their first successful update; newly created rows also start without a revision in this checkpoint. The revision is excluded from client JSON. State changes reuse the common store's conditional transaction support, including unique-name bookkeeping; supplied persistence conditions must not bypass revision or ownership checks. Older writers do not enforce these guards, so rollout must avoid concurrent writes from old and new versions.

Create/start/stop completion is observed separately from writing the resulting state. A failed completion write is logged rather than followed by another write that could overwrite newer state. Definitive backend failures attempt to record `MISSING` only against the operation's original revision. Cancellation, timeout, and wrapped I/O failures without a confirmed result retain the reservation. This also covers a lost reply after Docker creates a container. Health-event and reconciliation failures are observed. Delete waits for backend deletion and conditional metadata deletion before returning success; failures propagate to the caller.

Each event subscription has its own generation. A failed generation detaches its waiters before reconnecting with bounded backoff. An event completes only the waiter that was present before publication. An outstanding wait dispatches its inspection on the compute executor so a slow Docker inspection cannot hold up the event stream. Health events must match the inspected Docker health and the latest observation for that container. Missing or contradictory health data does not trigger a metadata change.

Docker start/stop waits for the command to finish, then inspects the current container state even if its event wait failed or timed out. If Docker confirms the requested state, the operation completes successfully despite a lost event or transport error. If Docker reports a different stable state, completion records that observed state against the original revision. If inspection fails or Docker omits the running flag, `ComputeOutcomeException` marks the outcome unresolved and leaves `STARTING`/`STOPPING` reserved for startup reconciliation; it does not guess `MISSING`. A late lifecycle event triggers a fresh inspect and updates cached status only while the same container identity is still mapped. Restart discovery uses existing Docker labels and does not recreate an already discovered container.

Startup recovery is bounded by a 120-second default deadline, configurable with the `minicloud.instance.startup-deadline-seconds` JVM property. The deadline includes a store scan that blocks before returning its future. Recovery handles instances sequentially and checks the deadline before starting work for each row. If the deadline expires, initialization fails and unsubscribes the health consumer; already-running backend calls are not forcibly interrupted, and their completion callbacks leave the reserved state intact after close. The next service startup inspects Docker and resumes recovery. An interrupted stop whose container is absent resolves to `MISSING` and never creates a replacement. Store initialization and Docker discovery happen earlier in application startup and remain governed by their own SDK/database timeouts.

The service registers live create, start, stop and delete work before backend dispatch. Shutdown rejects new API work and unsubscribes health events before draining those operations for up to five seconds by default. Set `minicloud.instance.shutdown-drain-seconds` to change the drain deadline (zero disables waiting). At expiry, shutdown proceeds to backend and worker cleanup; unresolved transitions remain reserved, and callbacks that observe closure skip follow-up starts and metadata writes. Docker requests and writes already issued may still finish. A pending deletion is retried on restart. This bounds the instance-operation drain, not blocking SDK/client close calls or the complete process teardown.

## Deletion reservation checkpoint

Delete authorizes the caller before reserving the current revision as `DELETING`. Only `RUNNING`, `STOPPED`, and `MISSING` may enter deletion; deleting an instance in `STARTING` or `STOPPING` returns a conflict without invoking the backend. The reservation competes with start/stop through the existing revision condition. If deletion wins, subsequent start/stop calls conflict; if start/stop wins, deletion must wait for that operation to finish and be retried. Stale readers lose the conditional write before making backend calls.

The service waits for backend deletion and then conditionally deletes the reserved row and its unique-name reservation. Success retains the existing HTTP 200 response shape. Backend or metadata failures propagate and leave `DELETING` intact: restoring the previous state would be unsafe because backend deletion may already have happened. Authorized retries of `DELETING` repeat idempotent backend deletion and retry metadata removal. A missing backend instance is a successful backend deletion. Failed attempts retain the instance name until metadata deletion succeeds. The object remains visible to authorized describe/list callers as `DELETING` while recovery is pending.

Concurrent retries may both invoke idempotent backend deletion. Only one conditional metadata deletion wins; a loser reports a conflict. After the row is gone, a fresh delete returns not found under the existing API contract. Retries are therefore safe for backend effects but do not promise identical HTTP responses.

Startup reconciliation resumes `DELETING` without recreating or starting it. A failure preserves the deletion intent for another authorized retry or restart. Recovery of a stable `RUNNING`/`STOPPED` row that requires backend changes first reserves `STARTING`/`STOPPING`, protecting it from concurrent deletion. Health events only mark stable `RUNNING` instances missing or restore `MISSING` to running; they cannot release a transitional or deletion reservation. Backend completion and persistence completion are observed separately, including during reconciliation, so a stale completion write does not trigger a second attempt to mark the instance missing.

This is not distributed backend fencing. Startup recovery assumes the previous service process has stopped; overlapping active service processes can still recover the same transitional row. Backend timeouts and transport failures may have uncertain effects, and failed futures do not cancel backend work. Revision conditions protect metadata and serialize competing API reservations, but do not establish that a timed-out backend command has stopped. Distributed ownership/leases and reconciliation of ambiguous backend outcomes remain follow-up work. Deploy the new enum and guards together; old writers cannot safely participate.

Verification includes isolated DynamoDB Local tests for concurrent writes, legacy revisions, stale completions, and competing start/deletion reservations. Service tests cover reservation-before-backend ordering, transitional deletion rejection, health events during pending operations, failed reservation with no backend effect, partial failures/retries, startup deletion recovery, and reserved startup repair. HTTP tests verify conflicts for deleting transitional instances and starting/stopping deleting instances. Run the full suite with DynamoDB Local on port 8000:

```powershell
$env:DynamoDbLocalAvailable = "True"
.\gradlew.bat test checkstyleMain checkstyleTest spotbugsMain
```

Do not proceed beyond this checkpoint until the user reports results.

## Periodic Docker reconciliation (MC-003)

After startup recovery, a single daemon thread waits 60 seconds between passes. Set the JVM property `-Dminicloud.instance.reconcile-interval-seconds=5` for a five-second delay or use zero to disable periodic work. Negative values fail initialization. Shutdown cancels the timer and interrupts the coordinator. Already issued SDK calls can finish. Shutdown issues no workload stop or removal commands.

Each pass scans metadata, lists all Docker containers again and strongly reads the current row by ID. A matching `minicloud.instance-id` label and canonical `/MiniCloud-<id>` name must agree. Duplicate identities, name collisions and unknown Docker states are skipped. An orphan with no row loses its cached mapping and emits a quarantine event on each observation. It remains untouched in Docker. A returning row can recover the mapping on the next pass.

| Metadata | Docker observation | Repair |
| --- | --- | --- |
| RUNNING or STARTING | absent, stopped or running | Recreate only if absent, start if needed and finalize RUNNING. |
| STOPPED or STOPPING | running, stopped or absent | Stop if running and finalize STOPPED. Record MISSING if absent. |
| DELETING | present or absent | Finish an explicitly reserved deletion, then conditionally delete metadata. |
| MISSING | any | Retain the health decision. No automatic restart. |

Stable rows reserve the transition before issuing a command. Every metadata write checks the previous revision. A pass skips IDs with live operations at any point from the start of its snapshot through its claim. A concurrent lifecycle mutation during a repair can receive a retryable conflict. No locks are held across SDK calls. Inventory failures defer the pass. Failed reads or repairs defer that ID, retaining uncertain reservations. The same single-controller assumption and client timeouts as startup recovery apply. Each completed repair emits an `InstanceRepairEvent` and log entry with the ID, intent, observation, action and result. No API schema or storage migration is required.
