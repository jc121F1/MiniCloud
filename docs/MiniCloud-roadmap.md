# MiniCloud roadmap

MiniCloud is a private cloud you can deploy on your own hardware. The aim is to bring the self-service model of a hyperscaler to a single server. You can provision compute, connect services privately, keep data independently of the machines running your code and grant each application just the access it needs.

Jack will use MiniCloud first for his own projects on one Docker host. Once another self-hoster can install and recover the same cloud independently, extend it across machines. MiniCloud uses familiar cloud concepts and its own CLI and APIs. AWS client compatibility is outside the plan.

## What exists today

MiniCloud already has accounts, credentials, access policies and basic instance management. It can control who sees and changes an instance and reconcile instance state after disruption. Jack accepted the [cold-host trial](tasks/MC-035-release-trial.md) on 2026-12-31 for the isolated Ubuntu 24.04.5 amd64 guest with Docker 29.1.3 classic overlay2 and Compose 2.40.3 only. Default-store identity remains unresolved. The [board](CURRENT_WORK.md) records seven accepted cards for sizing, metrics, volumes, networking, credentials, audit and client tools. Storage limits including retained volumes and the complete 0.2 recovery trial remain open.

## Proposed releases

| Release | What you can do | Where the promise ends |
| --- | --- | --- |
| **0.1 · Compute and access** | Launch any approved image, set resource limits, check readiness and logs, and let someone restart an instance without giving them control of the host. | Disposable workloads. Published ports are local to the host. |
| **0.2 · Private applications** | Put a client and a database on a private network. Allow only the client to connect. Replace the database instance while keeping its name, data and access rules. Restore both the cloud and the application from backup. | One host and one writer per volume. Upgrades and restores can interrupt service. |
| **0.3 · Build a cloud service** | Install a service in your account using the same resources and permissions as any application. The proposed first service is Queue. Developers can create queues and grant separate rights to send and process work. | Jobs can arrive more than once or out of order. Recovery assumes intact storage. |
| **0.4 · Run it independently** | Bring an existing project to a fresh installation, then upgrade, restore and remove it using the published guide. Two other self-hosters must complete the trial unaided. | The supported installation still fits on one host. |
| **0.5 · Add capacity** | Register another Docker host, place workers where capacity is free and drain a machine for maintenance. See which workloads are affected when a host disappears. | Local data stays on its host until explicitly moved. Extra capacity does not guarantee failover. |
| **1.0 · Plan around support** | Choose a supported setup with published limits, compatibility periods, tested upgrade paths and recovery procedures for each service. | Only services tested through host loss can claim to survive it. |

## Why this order matters

First make a single instance useful. Then make the resources around it useful in their own right. A volume should outlive an instance. A client should keep using the same private name after an upgrade. An application should have its own identity even when its owner is signed out.

Those capabilities also let a developer build a service for other people. Queue needs somewhere to run, durable storage, a private address and a way to check who may send or receive messages. If installing it requires a Docker login or special access to the platform database, MiniCloud is missing a capability that other service authors will need too.

## Where the catalogue can grow

A build pipeline illustrates how the services could fit together. A build stores an artefact in **object storage** and sends its key to a **queue**. A **worker group** scales up to process the backlog. A **notification service** tells subscribers when results are ready. A **scheduled job** or **event-triggered function** clears expired builds. Projects that need a shared database could provision one with backups and upgrades included.

These are candidates. Choose the next service according to what projects still have to run by hand. The common promise is that you can create resources, grant access, inspect failures and clean up through the same MiniCloud interfaces.
