# MiniCloud customer requirements for 0.1–0.3

These are proposed release gates for trusted projects on one Docker host. Each release keeps the promises of the previous one. The trials below describe what must pass. The figures are trial targets, not measured results.

After installation, use the documented MiniCloud CLI, API and recovery commands. If a routine task needs direct Docker or database access, the trial fails. Record the setup, failures, timings and any manual intervention.

## 0.1 · Run and control my own code

**Install and sign in.** Check Docker, ports and storage before declaring the host ready. Let me resume installation and claim the first account once. Reinstalling must preserve ownership and existing resources.

**Choose what runs.** I can launch any image the operator approves. I can set a name, command, arguments, non-secret environment values and limits on CPU and memory. Show the exact image digest and effective limits. Reject invalid settings before launch. A requested port listens only on the host’s loopback address.

**Operate safely.** I can discover the address, check readiness, read recent logs, stop, start and delete the instance. Distinguish a running process from a ready application. Show unknown health if no check exists. A deliberate stop survives a restart. Deletion frees the port and leaves unrelated workloads alone.

**Delegate and automate.** I can grant inspection and restart rights without granting access to logs or deletion. Check permissions on every request, including lists and direct lookups. Show stable resource IDs and ownership. Hide other accounts’ resources. Revocation applies on the next request.

Provide a repeatable script using the versioned API, structured output and meaningful exit codes. Report uncertain outcomes, a request ID and a recovery step. Retrying the same request with the same token returns the original instance and build even if the image tag moves. Changed settings must conflict.

**Release gate.** From a clean host with no cached images, install, sign in, run an Atlas test endpoint, verify its build and logs, then remove it. Aim for under 15 minutes including downloads. Try a second approved image. Lose a launch response, restart MiniCloud and retry. Require one instance and one endpoint. Diagnose a blocked image, failed download, busy port and immediate process exit.

Application data is disposable. Public access, an interactive shell and a web console can wait.

## 0.2 · Connect applications privately and protect their data

**Control connections.** I can create a private network with one subnet, launch two instances and discover their private addresses. Block incoming connections by default. Let me allow one client to reach a chosen TCP port and withdraw that permission. A stable private name points only to a ready replacement. Other accounts cannot connect.

**Keep ownership of data.** I can attach a size-limited volume at a chosen path and retain it when deleting an instance. Block deletion while attached and prevent a second writer, even after an interrupted detach. Show usage and enforce account limits for instances, CPU, memory and storage, including retained volumes.

**Run unattended.** Give each workload its own restricted identity. Rotate and revoke credentials without rebuilding images. Revocation must invalidate existing sessions. Document what happens when the person who granted access loses permission. Keep secrets out of configuration, status and logs. Show who changed a resource, when, what happened and how to recover.

**Recover deliberately.** Preserve accounts, permissions and resource bindings across reboots. Restart unexpectedly lost services once their state is known. Leave stopped instances and completed jobs alone. Show degraded status during outages. Use a supported self-hosted store for platform records. Support offline backups of the cloud and application data. Warn before rollback discards later writes.

**Release gate.** Connect a client to a key–value store. Verify allowed and blocked traffic before and after reboot. Replace the store, check its name and data checksum, and reject the old credentials. Roll back a faulty upgrade. Interrupt a detach and prove a second writer cannot start. Take the original host offline and restore a backup on a clean host. Reissue credentials, verify permissions and data, and report downtime and the last recovered write.

Planned downtime is acceptable. Routing between networks and automatic failover are out of scope.

## 0.3 · Build and use a service

**Install independently.** Once an operator approves its actions, a service author can package a repeatable deployment using ordinary compute, networking, storage and identity APIs. The service can check a verified caller’s permissions for its own resources. If it cannot check, return a retryable error without changing data.

**Use Queue.** An owner can create, inspect, configure and remove queues. Require confirmation before discarding messages. Restrict producers to sending and workers to receiving and acknowledging on assigned queues. A service upgrade must preserve the private address and support rollback. Show backlog, oldest waiting time, retries and failed deliveries without exposing message contents.

**Handle interruptions.** Confirm sends only after saving messages durably. Enforce size, retention and capacity limits. Give one worker at a time a renewable claim. Require the current claim receipt to acknowledge work and redeliver unfinished work. Move repeated failures to an inspectable dead-letter queue for replay. Delivery is unordered and at least once. Workers must prevent duplicate results.

**Release gate.** Install Queue in two accounts. Verify isolation and repeat installation without duplicates.

In Automation Lab, submit 1,000 test jobs to summarise artefacts. Give each a unique ID and allow three attempts. Stop a worker after saving its result but before acknowledgement. Restart Queue with work outstanding. Simulate a full disk and verify that new sends fail without losing accepted work. Free space and resume.

Confirm redelivery, 990 unique results, ten deliberate failures in the dead-letter queue and nothing outstanding. Fix and replay those ten. Require 1,000 unique results with no duplicate effects. Upgrade and remove one installation without affecting the other. Retain its data by default.

This tests process recovery. Restoring an older backup can lose newer messages or repeat work.
