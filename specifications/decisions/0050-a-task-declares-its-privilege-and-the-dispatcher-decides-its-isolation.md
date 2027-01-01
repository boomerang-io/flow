# 0050 — A task declares its privilege; the dispatcher decides where an elevated task runs

**Status:** accepted · **Date:** 2027-01-01

## Context

The Kubernetes dispatcher set no security context, so every task pod ran with the cluster's defaults: the image's user
(root for most seeded tasks), privilege escalation allowed, and usually no seccomp filter. Some tasks genuinely need
more (a rootless image build needs `unshare` and `mount`), and hosted agent products isolate such work with a VM per
task rather than by relaxing a shared kernel.

## Options

| Option | Fits when | Cost / risk |
| --- | --- | --- |
| A. Profiles declared per task, isolation chosen by the operator on the dispatcher | Privilege and kernel isolation vary independently | One node flag and one dispatcher setting |
| B. A per-workspace "may elevate" toggle as well | A shared production cluster without a VM runtime, where only some teams may elevate | An administrator chore per workspace; the dispatcher setting already refuses that case |
| C. Separate "(root)" catalogue tasks instead of a node flag | Elevation should be a catalogue decision only | Duplicate templates for every task that may need it |
| D. Leave pods at the cluster's defaults | Single-tenant clusters with trusted authors | Root and no filter for every task |

## Decision

A, always on. A task template declares `securityProfile` (`restricted` by default, `elevated` for build-image), and a
workflow node may raise it with `elevated: true`, never lower it (`engine/DAGUtility.java` `applySecurityProfile`). The
effective profile and, when a node raised it, who first saved the node elevated (recorded by the server) travel on the
task run's spec to the dispatcher. Restricted pods run as uid and gid 2000 with no escalation, no capabilities and the runtime's default seccomp
profile. Where an elevated pod runs is the dispatcher's `dispatcher.tasks.elevated.mode`: `sandbox` with
`dispatcher.tasks.elevated.runtimeClassName` (a VM runtime), `container` (a plain container with seccomp off, for local
and non-production installs), or `deny`, which ends the task `ProfileNotAllowed`. The dispatcher reports `isolation`
(`sandbox` or `container`) at start, recorded on the task run.

## Consequences

- Every task pod is hardened without anyone opting in; an elevated task is visible on its run with who elevated it.
- Scripts that ran as root (`apk add`, writes outside `/data`, `/workspace`, `/tmp`) fail until their node is elevated.
- Service-core cannot warn at save that an install refuses elevated tasks; the run ends `ProfileNotAllowed`. Add a
  registration capability if authors are caught by it.
- Revisit B when a team on a shared cluster without a VM runtime needs only some workspaces to elevate.
