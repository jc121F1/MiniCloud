# MiniCloud | Architecture and customer roadmap

29 December 2026 · Proposal for Jack Curtis · [Reviewed main at e18c85d](https://github.com/jc121F1/MiniCloud/tree/e18c85d01e6189fcb22783526d11ec7be9226924)

**First promise** — On one Docker host, install a private cloud, launch a real application, give it permission to use one queue, and recover it after a restart. Every step after installation should use a documented MiniCloud interface.

The first customer is you. The second is another self-hoster who has never seen the code. A third customer matters from day one, the developer building Queue. If that developer needs Docker access, a direct connection to the identity database or an undocumented admin operation, record the missing primitive and close the gap.

Use native APIs and familiar cloud semantics. Keep Docker as the execution backend through multi-host. Target trusted workloads on operator-owned machines. Account policy boundaries and container isolation are separate concerns. Hosting arbitrary third-party code is outside this roadmap.

## 1 · What the repository changes about the plan

| Finding on main | Consequence |
|---|---|
| [Authz design](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/docs/authz-design.md) and [catalog](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/src/main/java/jc121f1/dagger/AuthorizationCatalogModule.java) already provide action descriptors, resource references, policies, credential restrictions and audit. [HTTP](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/src/main/java/jc121f1/wbs/services/AuthzWebService.java) manages policies. Evaluation happens inside the process. | Keep the evaluator. Provide a small authenticated decision API for independently deployed services. Begin with an operator-approved Queue action catalog. Dynamic service registration can wait. |
| [InstanceServiceImpl](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/src/main/java/jc121f1/services/instance/InstanceServiceImpl.java) authorizes mutations and filters lists by account and describe permission. The list starts with the full store. [MC-004](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/docs/tasks/MC-004-instance-authz-ownership-tenancy.md) still says unassigned. | Reconcile the card against existing tests, legacy ownership handling and live-store evidence. Avoid a second implementation. Move to account-indexed reads with authorization-aware pagination before large inventories. |
| [Lifecycle contract](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/docs/instance-lifecycle.md) covers revisions, deletion reservations, uncertain outcomes and startup recovery. [MC-003](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/docs/tasks/MC-003-state-reconciliation.md) adds periodic repair. | Reuse recovery rules. A timer can race an active operation even in one process. Guard in-flight work, inspect uncertain outcomes and quarantine ambiguous resources. Keep one active controller until backend fencing exists. |
| [Create request](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/src/main/java/jc121f1/model/instance/api/request/CreateInstanceRequest.java) accepts name, CPU, memory and optional token. [Docker backend](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/src/main/java/jc121f1/services/instance/compute/docker/DockerComputeBackend.java) fixes the image to jc121f1/alpine. Token replay compares only name, CPU and memory. | Image selection must travel through persistence, retries and recreation. A retry with a different image or mount must conflict. Replaying a mutable tag must preserve the original resolution. |
| [ServiceModule](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/src/main/java/jc121f1/dagger/ServiceModule.java) points DynamoDB to localhost:8000 with dummy credentials. AWS [limits DynamoDB Local to development and testing](https://docs.aws.amazon.com/amazondynamodb/latest/developerguide/DynamoDBLocal.UsageNotes.html). | Keep the development setup for fast progress. Select a supported self-hosted metadata store before entrusting real state to it. A volume attached to the emulator does not settle this decision. |
| [Board](https://github.com/jc121F1/MiniCloud/blob/e18c85d01e6189fcb22783526d11ec7be9226924/docs/CURRENT_WORK.md) has 26 cards. Image, ports and logs sit ahead of volumes, CLI and DNS. A managed queue and workload identity delivery lack dedicated cards. | Reorder useful slices around customer journeys. Leave existing approvals and dependency records intact until scopes are agreed. |

**Review scope.** Static review of main, design notes, task cards and test coverage by inspection. No runtime or benchmark claims. The read-only board check in a full-history Linux checkout reported six missing local branch or worktree errors on MC-001/002/005 and two dependency warnings. Separate portable board checks from workstation checks. No project files or statuses changed.

## 2 · Customer roadmap

These are proposed release gates. Counts and times are targets to validate, not measurements or delivery estimates.

| Release | Customer outcome | Demonstration and exit gate |
|---|---|---|
| 0.1 · Run my code | You deploy a disposable Atlas HTTP fixture or an Automation Lab worker from a pinned image. | From a clean Docker host, install, bootstrap an owner, deploy, reach the private health endpoint, read logs and remove it in under 15 minutes. Repeat after a control-plane restart without duplicate resources. |
| 0.2 · Keep my state | You replace an application instance without losing data or changing client configuration. | Attach a retained volume and stable private name. Replace the instance, verify the data, revoke its old credentials and restore a backup on a clean host. Exercise a failed upgrade. |
| 0.3 · Delegate background work | An Automation Lab producer submits a bounded job. A worker processes it with separate permissions. The same queue service can be installed in another account. | Run 1,000 identified jobs, interrupt consumers and restart Queue. Every accepted job is accounted for as completed, pending or dead-lettered. Report duplicate deliveries separately. Confirm denied actions and no duplicate downstream effects. |
| 0.4 · Install it without Jack | Another self-hoster runs a private application and Queue using a published release. | Two independent testers install unaided, upgrade, restore and uninstall. Record time, failed steps, manual interventions, idle RAM and storage growth. At least one keeps a real workload running for a week. |
| 0.5 · Add capacity | You add a second Docker host and place stateless workers near available capacity. | Drain a host, partition it and reconnect it. Show placement decisions, predictable degraded status and no competing writers. A local volume stays pinned until explicitly migrated. |
| 1.0 · Depend on it | A self-hoster can operate a documented, supported topology across releases. | Publish a compatibility window, tested backup and upgrade paths, recovery times, capacity limits and failure behaviour. State precisely which services survive host loss. |

**Adoption test.** Ask each trial user to bring an existing Compose application. Watch when they need the Docker CLI, host paths or database access. Ask what they would leave on MiniCloud next week. If the common answer is “nothing”, prioritise the missing operational benefit before growing the catalog. Track repeat deployments, successful restores and time to diagnose a failed launch.

## 3 · Target architecture

Keep the Java 25, Javalin and Dagger control plane as one deployable application. Preserve service-owned interfaces and stores. Ship Queue as an ordinary OCI image so its deployment exercises the customer path.

| Layer | Owns | Dependency rule |
|---|---|---|
| Host bootstrap | Installer, Docker connection, persistent metadata, first owner, recovery tools and control-plane process | Must start and restore with zero managed workloads running. |
| Control plane | Auth, Authz, catalog, instance intent, volume and endpoint records, placement, operations and audit | Owns desired state. Uses direct module calls locally. Never needs Queue to launch or recover Queue. |
| Host execution | Docker adapter, image resolution, private networks, volume attachment, observations and logs | Only the platform manages Docker. Start in-process. Introduce a host agent at the second host. |
| Service layer | Queue image, message persistence, delivery semantics, metrics and upgrades | Uses published compute, volume, endpoint, identity and policy interfaces. Owns its data schema. |
| Application layer | Producer, worker and later event-driven applications | Uses the same deployment tools and identity contracts as Queue. |

**Failure boundary.** Running containers should continue during a controller restart. Operations requiring a fresh authorization decision return a retryable unavailable error while Authz is down. This includes protected Queue calls in the initial design. Measure that dependency explicitly. Avoid cached allows until revocation and outage behaviour have a defined contract.

### The minimum reusable primitives

1. **Launch spec.** Persist requested image, resolved digest, command, arguments, non-secret config, resource limits, restart behaviour and later attachment references. Compare normalized caller intent on token replay before resolving tags again. Supply migration defaults for old rows. Use the stored digest on recovery. Verify CPU and memory enforcement on the actual Linux host.
2. **Execution and recovery.** Distinguish a one-shot job from an always-on service. Record desired state, observed state, version and last error. A completed job stays completed. A deliberately stopped service stays stopped. Repair only confirmed drift against the current revision. Surface a reason, bounded retry and request ID before building a generic workflow engine.
3. **Reachability.** Start with a private Docker network per account, service aliases and explicit port publication. Give the platform a way to expose Auth/Authz privately to workloads. Publish an endpoint only when ready. Make replacement and rollback preserve the client name. Defer subnet APIs, load balancing and public DNS.
4. **Persistent volume.** Offer create, attach, detach, retain, delete and offline backup/restore. Restrict the first release to one writer on one host. Verify detachment before reassignment. Instance deletion retains data by default. Protect against disk exhaustion and document the restore point.
5. **Workload identity.** Build on existing credential exchange and policy intersection. Bind a dedicated credential to an instance, deliver bootstrap material through a restricted runtime mount, rotate it and revoke on replacement. Keep secrets out of specs and logs. Test what happens when the credential creator loses permission. Defer roles unless creator coupling blocks unattended operation.
6. **Operator experience.** Provide a small CLI or scriptable client over versioned APIs, structured errors, logs, readiness, usage and bounded quotas. Include a deployment recipe with idempotent steps, outputs, status, cleanup and explicit data retention. Extract a generic deployment controller only after a second service repeats the pattern.

### Metadata decision before 0.2

My preferred candidate is an installer-managed PostgreSQL instance outside managed compute. This is a recommendation to test. It costs an extra process and requires adapting the existing stores. Keep it separate from service data and avoid a wholesale persistence rewrite before the first application runs.

Start with a vertical comparison covering instance creation, account-scoped token replay, unique-name handling, conditional revision changes and policy attachment consistency. Run the same contract tests against the existing development adapter and the candidate. Include concurrent creates, stale deletes, crash recovery, migration and restore. Inventory identity, credential, session and policy stores too. Choose one supported deployment path, document rollback and prevent mixed writers. If the adapter cost dominates, evaluate another self-hosted implementation against those same tests before committing.

## 4 · Queue as the architecture test

**First topology.** One Queue deployment per participating account, serving many logical queues on one retained volume. Use a transactional embedded database such as SQLite inside the service. Acknowledged sends require a durable commit. This topology avoids a shared cross-account data plane and a database service prerequisite. It costs one process per participating account and offers no automatic host failover.

**Installation contract.** An operator enables the Queue action descriptors. An account owner runs a versioned recipe through normal APIs to create a volume, bind a service identity, launch the image, connect the volume and publish a private endpoint. The recipe waits for readiness and returns the endpoint. Re-running it converges on the existing deployment. An upgrade stops the writer, backs up state, replaces the image and verifies health before resuming traffic. Restore the compatible snapshot if schema rollback requires it.

**Authorization contract.** The existing policy HTTP surface needs one addition for remote decisions. Authenticate the calling service independently of the end user. Bind its approved namespace and account to the service credential. Verify the original caller’s proof through Auth. Resolve the queue resource from durable service state. Authorize creation against the account and data operations against a resource such as `mc:queue:a-123:queue/q-42`. Never accept a client-provided principal or account as proof. Check current policies before effects. Distinguish denied from unavailable. Log decision and request IDs without message bodies.

| Caller | Allowed work | Boundary to exercise |
|---|---|---|
| Owner | Create, configure, inspect and delete queues | Listing is account and policy scoped. Deletion has explicit nonempty behaviour. |
| Producer | Send to one queue | Cannot receive, acknowledge or administer it. |
| Worker | Receive, extend visibility and acknowledge on one queue | Cannot publish or use another queue’s receipt. |
| Queue process | Request scoped decisions and use its own mounted data | No Docker socket, platform database credentials or general policy administration. |

**Delivery contract.** Start with unordered, at-least-once delivery. Send returns a message ID after commit. Receive atomically leases eligible messages and issues a fresh receipt per delivery. Acknowledge and extend require the current, unexpired receipt. After timeout the message can be delivered again. Reject stale receipts, cap delivery attempts and move exhausted messages transactionally to a dead-letter queue. Bound payload, retention and disk usage. Add long polling once basic lease behaviour is correct. Defer FIFO and exactly-once claims.

**First useful workload.** Let Automation Lab enqueue a read-only artifact summarisation job keyed by repository and commit. The worker stores the result under that key before acknowledging. Kill it between those steps. Redelivery should find the existing result and finish safely. Start with synthetic payloads, then shadow the current workflow before moving ownership. Keep the existing dispatch path available during the trial and ensure only one path produces external effects.

**Evidence for release.** Test two simultaneous receivers, lost send responses, crash after commit, restart during leases, disk full, revoked caller, unavailable Authz, foreign account and restore. Report queue depth, oldest message age, in-flight count, retry and dead-letter counts, authorization latency, throughput and disk use. Reconcile by unique job ID. A backup restore can replay work or lose writes since the backup. Document that separately from process restart guarantees.

## 5 · How the platform grows

| Next service | Reuses | Capability it forces |
|---|---|---|
| Scheduled jobs | Queue, workload identity and compute | Persist schedules, define missed-run behaviour and deduplicate job launches. First prove this with a periodic Automation Lab task. |
| Object storage, MC-023 | Volumes, endpoints, identity and quotas | Store build artifacts by key, support streaming and checksums, add retention and scoped access. Queue carries references to large objects. |
| Worker groups, MC-025 | Compute, Queue metrics, quotas and reconciliation | Scale on backlog age with bounded concurrency, cooldown and drain. Start on one host if capacity permits. |
| Managed database | Volumes, workload identity, private endpoints and backup | Automate restore tests, upgrades and credential rotation for application databases. Keep bootstrap metadata independently recoverable. |
| Multi-host and HA, MC-022/026 | Host inventory, placement and operation history | Add authenticated agents, heartbeats, reservations, host affinity and fencing. Demonstrate quorum or equivalent single-writer ownership before automatic failover. |

Sequence the second service by real demand. Choose object storage ahead of scheduled jobs if artifact handling blocks real adoption. Queue becoming useful to other services is the strongest evidence that the primitives compose.

## 6 · Proposed execution order

The following are proposed work packages. Existing task approvals do not automatically cover changes of scope. No new IDs have been reserved.

| Order | Work and existing cards | Acceptance evidence |
|---|---|---|
| 1 | Close evidence gaps for MC-001/002/004/005. Check MC-006 licence and distribution readiness. | Map each criterion to a test or open gap. Run the documented real-store and Docker suites. Record acceptance separately. MC-003 depends on MC-002 and MC-006 on MC-001. |
| 2 | MC-007 plus the command/config slice of MC-008. Add launch-spec migration and replay tests. | Create two different real images. Retry with the same token, reject changed intent and recreate from the pinned digest. |
| 3 | MC-009, logs from MC-010, readiness from MC-011 and a minimal client from MC-018. Add a repeatable install and first-owner flow. | Run the 0.1 demo from a clean machine. Capture a failed image pull and show how to diagnose it. Defer exec and console. |
| 4 | MC-003 periodic repair and a metadata adapter trial. Begin these alongside launch work once dependencies permit. | Exercise drift during active create/delete, Docker outage, restart and restore. Confirm unrelated containers are untouched. |
| 5 | MC-013 retained storage, targeted private networking from MC-014/024, quota basics from MC-012 and workload credential delivery adjacent to MC-015. | Pass the replacement and restore gate. Verify private reachability, revocation and single-writer behaviour. |
| 6 | Add scoped remote authorization, Queue recipe and Queue service. Extend audit and metrics from MC-017/021. | Deploy with a normal account, run the failure matrix and publish the 1,000-job reconciliation report. |
| 7 | Independent installer trial, then MC-022 placement when capacity requires it. | Publish reproducible onboarding and recovery results before committing to wider operational support. |

**First implementation ticket**

**Context.** The Docker adapter always starts Alpine. A customer cannot run their own service, and the current replay check ignores any future image field.

**Work.** Extend MC-007 with a persisted image reference and resolved digest. Carry it through validation, creation, retry and restart. Define the default for legacy records. Update the API description and provide a reproducible Docker example.

**Acceptance criteria.** Two different pinned images run through the API. Same account, token and intent return the same instance. A changed image conflicts. Recovery uses the stored digest. An unavailable image produces a diagnosable error without an orphan. Existing callers and old rows retain documented behaviour.

**Decision rule for the backlog.** Promote a capability when it enables a named customer journey, removes a privileged shortcut from a managed service, or fixes a demonstrated recovery problem. Keep a second compute backend, comprehensive VPC APIs, webhooks, a full console and active-active control planes behind those milestones.
