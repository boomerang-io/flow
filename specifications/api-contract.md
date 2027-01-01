# API contract

`service-core` serves three groups of routes, split by who calls them: the public API under `/api/v2`, the sign-in routes the webapp's server calls under `/internal/v1`, and the dispatcher wire under
`/dispatcher/v1`. This document states the rules every public route follows; route-level detail is the OpenAPI document springdoc serves at `/api/docs/spec`
(`service-core/src/main/resources/application.properties:213,221`), which `OpenApiDocumentTest` pins to cover the public API and the dispatcher wire and leave out `/internal/`
(`service-core/src/test/java/io/boomerang/core/config/OpenApiDocumentTest.java:49-56`). The public API alone is the `api-v2` group at `/api/docs/spec/api-v2`
(`core/config/OpenApiConfiguration.java:139-157`), checked in as `contracts/api-v2.yaml` with every object's keys sorted; `ApiContractTest` fails when the served document and the file differ and
rewrites the file under `-Dcontract.update=true` (`service-core/src/test/java/io/boomerang/core/config/ApiContractTest.java:52-64,85-100`). `contracts/dispatcher-v1.yaml` and `DispatcherContractTest`
do the same for the dispatcher wire. The document requires a bearer token or the `x-access-token` header on every route; the GitHub callback and the four Slack routes, which verify the request
themselves, declare none, and `/webhook`, `/event` and `/callback` also take the `access_token` query parameter (`core/config/OpenApiConfiguration.java:228-260`, "Authentication: how a caller becomes
a `Token`" in `authorization.md`). Each operation states the permission its handler is checked against, read from its `@AuthCriteria` or `@AuthExempt` by the rule the authorization manager enforces:
an `x-flow-permission` extension, `{permission, tokens}` or `{exempt}` with the reason, and a closing sentence in its description (`core/config/OpenApiConfiguration.java:161-185`, `core/security/AuthCriteriaAuthorizationManager.java:81-107`). Every operation has its own `operationId`, a verb and the resource (`queryWorkflowRuns`, `getWorkspace`), named on the handler where the method name does not say it; `ApiContractTest` fails on springdoc's numbered fallback such as `query_8` (`ApiContractTest.java:104-119`).

## URL shape

A resource a workspace owns sits under `/api/v2/workspace/{workspace}/...`; everything else is global. Controller
paths are relative to `service-core/src/main/java/io/boomerang/`.

| Scope | Prefix | Controllers |
| --- | --- | --- |
| Workspace-scoped | `/api/v2/workspace/{workspace}/{workflow,workflowrun,taskrun,task,action,schedule,insights}` | `workflow/WorkspaceWorkflowControllerV2.java:40`, `workflow/WorkspaceWorkflowRunControllerV2.java:34`, `workflow/WorkspaceTaskRunControllerV2.java:24`, `workflow/WorkspaceTaskControllerV2.java:34`, `workflow/WorkspaceActionControllerV2.java:33`, `schedule/WorkspaceScheduleControllerV2.java:36`, `workflow/WorkspaceInsightsControllerV2.java:30` |
| Artifacts | `/api/v2/workspace/{workspace}/workflowrun/{id}/artifacts[/{name}]`, `/api/v2/workspace/{workspace}/artifacts[/{artifactId}]` | `workflow/WorkspaceArtifactControllerV2.java:43` |
| Workspaces | `/api/v2/workspace[/{workspace}]` | `workspace/WorkspaceControllerV2.java:37` |
| Global | `/api/v2/{user,profile,token,task,taskrun,parameters,insights,integration,webhook,event,callback}` | `core/UserControllerV2.java:31`, `workspace/UserWorkspaceControllerV2.java:31`, `workspace/ProfileControllerV2.java:35`, `core/TokenControllerV2.java:35`, `workflow/TaskControllerV2.java:35`, `workflow/TaskRunControllerV2.java:24`, `workflow/ParameterControllerV2.java:30`, `integrations/IntegrationControllerV2.java:51`, `event/WebhookEventControllerV2.java:34` |
| System | `/api/v2/{settings,activate,context,features,navigation}`, `/api/v2/system/outbox`, `/api/v2/audit` | `core/SystemControllerV2.java:39`, `event/OutboxControllerV2.java:31`, `core/audit/AuditControllerV2.java:48` |
| Dispatcher | `/dispatcher/v1` | `dispatcher/DispatcherControllerV1.java:54` |
| Webapp server only | `/internal/v1/auth/{config,exchange,logout}` | `core/InternalAuthControllerV1.java:35` |

The prefix says who the caller is, so whatever fronts `service-core` can route by it. A front door SHOULD route
`/api/v2/**` only, and `/dispatcher/v1/**` as well when a dispatcher runs outside core's network. `/internal/v1/**`
MUST NOT be routed from outside: only the webapp's server calls it, at `CORE_SERVICE_INTERNAL_ORIGIN`
(`client-web/src/Config/serverFetch.ts:34-36`, `client-web/src/Config/servicesConfig.ts:27,63-65`), and springdoc leaves it out (`service-core/src/main/resources/application.properties:221`). The prefix is a routing boundary, not a
credential: a caller that reaches `service-core` directly reaches it too.

`{workspace}` is the workspace's name; there is no `/api/v2/team/...` route. With `flow.workspace.single=true` a
workspace-scoped request naming any workspace but `system` is `404 WORKSPACE_INVALID_REF` (`core/security/SingleWorkspaceInterceptor.java:37-44`). `GET /api/v2/taskrun/{id}/log` has no workspace segment:
it is authorised through the owning run, serves the origin task run's log for a task a scoped retry carried over,
and is scrubbed of the run's secret values (`workflow/WorkflowRunService.java:574-610`).

## Routes with their own rules

**Artifacts.** A run's list holds its artifacts, expired ones and the workflow-scoped ones it uploaded included, but no task log or unfinished upload (`workflow/ArtifactService.java:476-483`). A download streams through `service-core`; an expired or replaced artifact is `410 ARTIFACT_EXPIRED` (`:651-662`), and with no artifact store `503 ARTIFACTS_NOT_CONFIGURED` (`:635-641`). The workspace list is largest first and takes `statuses` (default `available`), `scope` (`run`, `workflow`, or `log` for task logs, listed only when asked) and `workflow`, a name (`:508-550`).

**Workflow templates** are the system workspace's workflows of `type` `template` or `starter`, authored through its ordinary workflow routes; that `type` on a body to any other workspace is `400
WORKFLOW_TEMPLATE_SYSTEM_ONLY` (`workflow/WorkflowService.java:2699-2707`). There are no template routes: a workspace sees them through its own workflow routes. `GET …/workflow/query` lists, beside
its workflows, the active templates and starters whose name none of its workflows carries and that none links, each with its `type`; `types=workflow|template|starter` narrows, a workflow stored with no type counting as `workflow` (`:387-394,1735,2536-2558`); one created without a type stores `workflow` (`:1827`). Each listed workflow carries the read-only, computed `unmetered`: true when its runs use none of the
workspace's monthly quotas, a workflow of the system workspace the `quotas` setting `unmetered.workflows` names or a link to one, worked out from one settings read for the page
(`:430-440`, `core/UnmeteredWorkflows.java:135-147`); it is never stored, and a body that sends it is ignored.
The reads by name (get, compose, changelog, export, available parameters) answer the template or starter of a name the workspace has no workflow of (`:303-314,2502-2511`); a workflow of the same name
hides it. A starter is copied, its body with `type` `workflow` posted to `POST …/workflow`; its submit is `400 WORKFLOW_TEMPLATE_INVALID_REF` (`:2515-2524`). A template runs through a link, a workflow
of the workspace with `templateRef: {name, version}` that shows the template's tasks and params read-only under its own name, labels and triggers and runs the template's pinned or latest revision as
its own run (`:2339-2340,2718-2732,2745`). The first use makes the link: `POST …/workflow/{template}/submit` creates it under the template's name and runs it (`:742-747,2586-2652`); `PUT …/workflow` naming a
template creates it and applies display name, description, icon, labels and triggers, tasks and params ignored (`:673-685`). A missing template or version is `400 WORKFLOW_TEMPLATE_INVALID_REF`;
deleting a template a link names is `409 WORKFLOW_TEMPLATE_IN_USE` (`:1068-1076`). `PATCH …/workflow/{name}` with `{type}` changes what a workflow is, its revision untouched: a shared kind is the system
workspace's alone, a link is refused one, and a template that workspaces still link stays one, `409 WORKFLOW_TEMPLATE_IN_USE` (`:1030-1067`).

**Workspaces.** `externalRef` is an embedding product's own id for the record a workspace mirrors: set once at create, never patched (a `PATCH`
carrying one is ignored), read by every reader. `GET /api/v2/workspace/query?externalRef=` answers the one carrying it within the caller's access; a
create naming one already carried is `409 WORKSPACE_EXTERNAL_REF_TAKEN` with that workspace's name, whatever name it asks for, so a retried
create reads it instead; the reference is checked before the name (`workspace/WorkspaceService.java:188-203,334-335,510-513`; unique sparse index `external_ref`). `GET`, `PATCH` and `DELETE /api/v2/workspace/{workspace}` take the workspace's id or its name, read from the graph node the access check reads, so the two always agree; a name two workspaces hold, as a 3.5 upgrade can carry over, names neither and is `404 WORKSPACE_INVALID_REF`, while each id still names its own (`workspace/WorkspaceService.java:159-184`). A name, on create or on a rename, is already in its canonical form, lower-case letters, numbers and hyphens, the form the uniqueness check compares; any other is `400 WORKSPACE_NAME_NOT_CANONICAL`, whose message names the form to send, and is never rewritten; a name shaped like an id is `400 WORKSPACE_NAME_RESERVED` (`:872-881`). A rename takes a name no other workspace holds and no reserved one: `422 WORKSPACE_NON_UNIQUE_NAME`; the `system` workspace, and any holding a reserved name, keeps its name, `400 WORKSPACE_NAME_RESERVED`; the stored name sent back unchanged renames nothing (`:888-897`). A rename changes the workspace's URLs, so webhook and event URLs, links, API clients, dispatcher claim filters and exported task references naming the old name stop working; it moves the workspace's tokens issued for the old name to its id in the same patch (`:377-382`, `core/TokenService.java:613-628`). A workspace token is issued for the workspace's id; `GET /api/v2/token/query?principals=` lists a workspace's tokens issued for its id and, for one never renamed, its name, whichever form is asked for (`core/TokenService.java:437-451,656`). `DELETE` on a workspace that does not exist or is out of reach is `404 WORKSPACE_INVALID_REF`; a delete removes its workflows, tokens, approver groups and any integration installation no other workspace links (`:395-439`).

**Task catalogue.** `/api/v2/task` has the same operations as a workspace's catalogue, `DELETE` included
(`workflow/TaskControllerV2.java:294`); a delete is `409 TASK_DELETE_IN_USE` while a pending, queued or running task run references the task (`workflow/TaskService.java:1013-1020`). A task's `type` is fixed: an apply, in either catalogue, sending a different one is `409 TASK_TYPE_IMMUTABLE` (1408) and saves nothing, and one sending none, as the Tekton format does, keeps it (`workflow/TaskService.java:766-774`); a new type takes a new task name. A task's `spec.securityProfile` (`restricted`, the default, or `elevated`) is the privilege its runs get unless a workflow node's `elevated: true` raises it, never lowers it; a task run shows the effective `spec.securityProfile`, `spec.elevatedBy` when a node raised it, and `isolation` (`sandbox` or `container`) once a dispatcher starts it (`dispatcher-contract.md`, "Starting").

**Run purge.** `DELETE /api/v2/workspace/{workspace}/workflowrun/{id}` removes a run with everything it owns and its lineage in that workspace, cancelling one in flight first (`workflow/WorkspaceWorkflowRunControllerV2.java:259`; what goes, and the wait for a dispatcher's terminate poll, are in `data-model.md`, "Artifacts" and decision 0045). `DELETE …/workflowrun?labels=k%3Dv` does the same for the workspace's runs carrying every label, oldest first, a page of 50 a call, runs the sweep already holds left out (`workflow/WorkflowRunService.java:475-512`); no `labels` is `400 QUERY_INVALID_FILTERS`. Both answer `{purged, scheduled, remaining}` (`common/model/WorkflowRunPurge.java`): runs removed now, runs left to the sweep, and matches left for the next call. A run that does not exist counts in neither, so a repeated call answers the same; one in another workspace is `404 WORKFLOWRUN_INVALID_REFERENCE`. Both need `workflowrun/delete` (the owner and admin roles; `editor` and `operator` have no delete, `seed/roles.json:16-28`) and are audited `DESTRUCTIVE` with the id or the labels, never a value.

**Integrations.** `POST /api/v2/integration/{github|slack|google|microsoft}/share` with `{workspace, shared}`, plus a form integration's `values` by field name, shares, or stops sharing, those credentials with the workspace's tasks as read-only parameters (`parameters.md`, "Parameters an integration manages"); it needs `integration/write`, and another name is `404 INTEGRATION_INVALID_REF` (`integrations/IntegrationControllerV2.java:303-332`). A user's parameter of a field's name is `409 INTEGRATION_PARAM_EXISTS` and workspace parameters off `400 INTEGRATION_PARAMS_DISABLED`; unknown, missing or misplaced `values` are `400` (1910-1912); GitHub issuing no token is `502 INTEGRATION_TOKEN_FAILED` and an expiring Slack token `400 INTEGRATION_TOKEN_ROTATES` (`integrations/IntegrationService.java:139-191`). `GET /api/v2/integration?workspace=` gives each template's `kind`, `fields` (a linked form's with its values, a secret as `*****`), `shared` once linked, and Slack's signed authorize URL (`integrations/IntegrationService.java:88-111`, `integrations/SlackService.java:709-726`). Slack's redirect links its team to that workspace, one per workspace (`409 INTEGRATION_ALREADY_LINKED`); `POST /api/v2/integration/slack/unlink` disconnects one workspace (`integrations/SlackService.java:525-653`, `integrations/IntegrationControllerV2.java:127-142`). `POST /api/v2/integration/github/unlink` with `{workspace, ref}` takes the record id (`GET`'s `ref`) or installation id: an unreachable workspace is `404 WORKSPACE_INVALID_REF`, one not owning it `403 INTEGRATION_UNAUTHORIZED`, an unknown installation `404 INTEGRATION_INVALID_REF`; it is audited and removes the record, link and parameters (`integrations/IntegrationControllerV2.java:286-301`, `integrations/GitHubService.java:394-423`).

**Event outbox.** `GET /api/v2/system/outbox` lists outbound event rows (`status`, default `dead`; `limit`, default 100). `PUT /api/v2/system/outbox/replay` requeues rows with a fresh retry budget, the named `ids` whatever their status or else every row in `status` (default `dead`), either narrowed by `olderThan` (epoch milliseconds), and answers `{"replayed": n}` (`event/OutboxControllerV2.java:44-97`, `event/OutboxService.java:58-82`). A row that failed delivery carries `lastError` (exception type and message, at most 1,024 characters) and a dead row `deadAt`; a replay clears both (`event/OutboxDispatcher.java:165-171`). Both routes need a `global` token with `system` permission.

**Audit trail.** `GET /api/v2/audit` returns a `Page<AuditEvent>`, newest first; `GET /api/v2/audit/stats` counts the same filters and window by outcome and adds the configured `captureEnabled`, `level` and `retentionDays` (`core/audit/AuditControllerV2.java:98,177-211`). Both read every workspace, so they need a global `system/read` grant; a workspace-scoped one is `PERMISSION_DENIED` (`:239-257`).

| Parameter | Accepts | Default |
| --- | --- | --- |
| `actor` | any part of an actor id or display name, ignoring case | none |
| `action`, `outcome`, `level` | comma-separated `AuditAction` / `AuditOutcome` / `AuditLevel` names | none (all) |
| `resourceType`, `workspaceId` | comma-separated resource types (`workflow`, `token`, …); workspaces, each by id or by name, a name read as the workspace that holds it now; a name two workspaces hold is `400 QUERY_INVALID_FILTERS`, ask by id (`core/audit/AuditControllerV2.java:224-238`) | none |
| `resourceId` | a single resource id | none |
| `from`, `to` | ISO-8601 instants, `to` exclusive | `from` = 30 days ago; `to` = no bound |
| `page`, `limit`, `order` (listing only) | 0-based page; page size, at most 100; `ASC`/`DESC` on `time` | `0`, `25`, `DESC` |

The default `from` keeps the page and its count on the `time` index (`core/audit/AuditControllerV2.java:54-61`). Each event carries `workspaceId`, the workspace's id, and `workspaceName`, its name when the event was recorded; a renamed workspace's history stays with it, and a workspace created under a deleted one's name starts with none (`core/audit/AuditEvent.java:20-37`). An event's `payload` holds request discriminators, never request or response content, and a write that changed a secret adds `payload.detail.secretsChanged` or `secretsCleared`, naming secrets, never values (`core/audit/AuditEvent.java:8-17`, `core/audit/SecretChangeHolder.java:15-24`). A write is level `WRITE` unless marked `DESTRUCTIVE` (`core/audit/Audited.java:45`), as deleting a workspace, a parameter, a workflow, a schedule, an artifact or a run and revoking a token are; deleting a catalogue task is not audited. The engine records each run's admission (`CREATE`) and completion (`UPDATE`), the completion with the run's `cumulativeDuration` in milliseconds and both with `unmetered: true` for a run of an unmetered workflow (`core/audit/WorkflowRunAuditBridge.java:74-157`); the monthly quotas count the `CREATE` events not marked unmetered and the `UPDATE` events' minutes (`core/audit/AuditQueryService.java:211-274`).

## Error response

An error the application raises is a `RestErrorResponse` (`service-core/src/main/java/io/boomerang/common/error/RestErrorResponse.java:7-12`), built by `core/RestExceptionHandler.java:50-72` for a `BoomerangException`, `:79-91` for a failed `@Valid` body (first field error only), `:98-116` for an unreadable parameter `type`, `:143-171` for an authentication failure, which also sends `WWW-Authenticate: Bearer`, `:177-182` for a missing permission, `:188-198` for any other exception, and `:206-221` for a framework error.

```json
{ "timestamp": "2026-09-01T10:00:00.000+00:00", "code": 1001, "reason": "QUERY_INVALID_FILTERS",
  "message": "Invalid query filters(labels) have been provided.", "status": "400 BAD_REQUEST" }
```

| Field | Source |
| --- | --- |
| `code`, `reason`, HTTP status | The `BoomerangError` constant (`common/error/BoomerangError.java:24-146`). Ranges: below 1000 mirror HTTP, 10xx generic, 11xx workspace, 12xx workflow, 13xx workflow run, 14xx task, 15xx task run, 16xx action, 17xx schedule, 18xx parameter, 19xx integration, 20xx artifact, 21xx dispatcher (`:17-20,122,136,145`). Every code names one reason and a published code never moves, pinned by `BoomerangErrorTest` (`:21-22`) |
| `message` | `service-core/src/main/resources/messages.properties`, keyed by `reason`, with `{0}` arguments (`:14`); an explicit exception message wins (`core/RestExceptionHandler.java:56-65`) |
| `cause` | Set only when `flow.error.include-cause=true` (default `false`) and the exception has a cause (`core/RestExceptionHandler.java:44-45,67-69`) |

The status never changes to fit the body. `PERMISSION_DENIED` answers HTTP `403` with code 403, whether the endpoint check or a service refuses (`common/error/BoomerangError.java:27`; `authorization.md`, "Layer 1"); an unauthenticated request stays `401`.
A framework error (an unsupported method or media type, a missing parameter, an unreadable body, an unknown route) keeps its status and headers, a `405` its `Allow`, with the HTTP status as `code` and `reason` (`405`, `METHOD_NOT_ALLOWED`) and Spring's detail as `message`. Anything else is `500 INTERNAL_SERVER_ERROR` (code 500) with a fixed message; the exception is logged, never sent. A failure inside a servlet filter, before the request reaches Spring MVC, still answers Spring Boot's default error body.

A `*_INVALID_REF*` reason answers `404`: the resource the path addresses does not exist, or the caller cannot reach
it. Blank, missing or unusable input is `400` under the matching `*_INVALID_REQ` reason (`common/error/BoomerangError.java:14-16`).
A reference inside a body that fails to resolve stays `400`, because the route exists and the payload is wrong: a node
naming a missing task is `WORKFLOW_INVALID_TASK_REF`, one with none `WORKFLOW_MISSING_TASK_REF`, at save and at submit
(`workflow/WorkflowService.java:1638-1701,2368`); one whose `type` is not its task's is `WORKFLOW_INVALID_TASK_TYPE` (1224) at save (`:1979-1986`).
A workflow with nothing between start and end saves, so work in progress keeps, but every submit of it (the route, a
webhook, an event, a schedule's fire, a retry, a child run) is `400 WORKFLOW_NOT_RUNNABLE` (1225) before any run exists
(`workflow/WorkflowService.java:1653-1659,2380`, `workflow/WorkflowRunService.java:1041-1045`). `TASK_INVALID_NAME` (1403) is a name that breaks the slug rules; a lookup,
changelog or delete naming a task that does not exist or is out of reach is `TASK_INVALID_REFERENCE` (1401, `404`; `workflow/TaskService.java:175-185,541-547,573-586`).

## Pagination and filters

Every list takes `page` (0-based), `limit` and `order` (`ASC`/`DESC`) as query parameters, none required, and
returns a Spring Data `Page<T>`. A missing `limit` returns every match in sort order (`common/util/PagingUtil.java:26-35`),
except on the audit trail, which pages 25 by default and at most 100 (`core/audit/AuditControllerV2.java:60-61,145`), and the
event outbox, 100 by default (`event/OutboxControllerV2.java:64-66`).

| List | Sorted on | Default `order` |
| --- | --- | --- |
| Runs, task runs | `creationDate` (task runs then `_id`, so pages stay stable) | `DESC` (`workflow/WorkflowRunService.java:307,358-360`) |
| Tokens, actions | `sort=<field>`, default `creationDate` | `DESC` (`core/TokenService.java:643`, `workflow/WorkspaceActionControllerV2.java:159`) |
| Workspaces, users | `sort=<field>`, default `name` | `ASC` (`workspace/WorkspaceService.java:518`, `core/UserService.java:422`) |
| Workflows, tasks, schedules | `creationDate` | `ASC` (`workflow/WorkflowService.java:1743`, `workflow/TaskService.java:864`, `schedule/WorkspaceScheduleControllerV2.java:134`) |
| Workspace artifacts | `size` | `DESC` (`workflow/ArtifactService.java:542`) |
| Audit trail | `time` | `DESC` (`core/audit/AuditControllerV2.java:145`) |

The workflow and task lists also take the direction under its pre-5.0.0 name, `sort=ASC|DESC`, when `order` is absent;
any other `sort` there is ignored (`common/util/PagingUtil.java:42-44`). The run, task run, action and token lists take
`fromDate`/`toDate` in epoch milliseconds.

List routes build their filters through one builder (`common/util/QueryCriteria.java`), so a filter means the same
on every route that takes it, and no filter matches everything (`:119-123`):

| Filter | Meaning |
| --- | --- |
| `labels` | URL-encoded `key=value` entries, comma-separated, all of which must match. Each entry is split once, on its first `=`, so `a%3Db%3Dc` matches the value `b=c`; a dot in a key matches its stored form, `#`. An entry without a key or a value is `400 QUERY_INVALID_FILTERS` (`:41-57`) |
| `fromDate`, `toDate` | Half-open: `fromDate` included, `toDate` excluded (`:25-33`) |
| `statuses`, `phase`, `types` | Read ignoring case; a value that names no constant is `400 QUERY_INVALID_FILTERS` (`:75-79,99-111`). On a field whose absent value reads as a constant, that constant also matches no stored value (`:86-97`) |
| `search` | Free text, ignoring case and taken literally (regex characters are quoted). The workspace list matches the start of `name` or `displayName` (`workspace/WorkspaceService.java:510-520`); the user list matches any part of `name`, `displayName` or `email` (`core/UserService.java:423,450-457`) |

The schedule list, `GET …/schedule/query`, takes `workflows`, `statuses`, `types` and `labels`; `labels` matches the
schedule's own labels (`schedule/WorkspaceScheduleControllerV2.java:122-130`, `schedule/ScheduleService.java:130-138`).
The workspace's schedules are found through `workflowRef` (the `workflow_lookup` index), and the labels filter those.

The task and workflow `/{name}/changelog` routes are not paged: they return every version in ascending order, so the
last entry is the latest (`workflow/TaskControllerV2.java:233`, `workflow/WorkspaceTaskControllerV2.java:299`,
`workflow/WorkspaceWorkflowControllerV2.java:214`; sorted by `workflow/repository/TaskRevisionRepository.java:13` and
`workflow/repository/WorkflowRevisionRepository.java:16`). A version's `author` is the server's record of who made it, a user's display name or a token's name, never the request's (`workflow/TaskService.java:457`, `workflow/WorkflowService.java:1879-1882`).
`GET /api/v2/profile` adds `workspaceMemberCount`, the people in any of the caller's workspaces counted once, and each of its `workspaces` carries the caller's `role` there (`workspace/ProfileControllerV2.java:69`, `workspace/WorkspaceService.java:950`). `PATCH /api/v2/profile` and `PATCH /api/v2/user/{userId}` leave a field the body omits as it is; a blank `displayName` clears it, so the user reads by `name` again (`core/UserService.java:485-489`).

## Public run models

`WorkflowRun` and `TaskRun` (`service-core/src/main/java/io/boomerang/common/model/`) are the public shapes; the
entities are separate classes and MUST NOT be returned from a controller. The dispatcher wire has its own models,
`DispatchWorkflowRun` and `DispatchTaskRun` (`dispatcher-contract.md`, "What a poll hands out"). Both public models are
`@JsonInclude(NON_NULL)`: a null field is absent (`common/model/WorkflowRun.java:38`, `common/model/TaskRun.java:27`).
In the contract, a run model's `required` list is what every response carries, and a property typed `[<type>, "null"]` may be sent as `null`: `RunResult.description` and every `TaskRunSpec` field but `timeout`, which those two classes write when unset. `TaskRunSpec` also passes undeclared properties through (`additionalProperties: true`). The lists apply to the `api-v2` group only (`core/config/OpenApiConfiguration.java:73-134,187-223`); `RunModelRequiredFieldsTest` checks them against a run just submitted, its task runs, both queried, and a superseded attempt. A task run's `name` and `type` and a run's `workflowVersion` are not required: saving a workflow does not refuse a task without a name or type, and a run upgraded from 3.5 carries a version only when the 3.5 record did (`workflow/WorkflowService.java:1909-1928`, `migration/_0012__V3MigrateRuns.java:211-214`).

| Rule | Where |
| --- | --- |
| No execution state is serialised. Entity-only on a workflow run: `claim`, `timeoutAt`, `pauseRequestedAt`, `waitingSince`, `retryCount`, `statusOverride`; on a task run: `claim`, `timeoutAt`, `retry`, `waitUntil`, `foreach`, `dependencies`, `preApprovedStatus`, `decisionValue` | `common/entity/WorkflowRunEntity.java:40,53,57,66,77,88`; `common/entity/TaskRunEntity.java:52-54,72,77,81,85,94`; pinned by `service-core/src/test/java/io/boomerang/common/PublicRunModelSerialisationTest.java:56-91` |
| Lineage is public: `trigger` (on `POST …/workflow/{name}/submit` the caller's, never the body's: `manual` for a person signed in to the webapp, a `session` token, and `api` for any other token or the security-off admin, both refused `WORKFLOWRUN_TRIGGER_DISABLED` while the Manual switch is off, and a body naming any other trigger `400 WORKFLOWRUN_INVALID_TRIGGER`; schedules, webhooks, events, GitHub, child runs and retries stamp `schedule`, `webhook`, `event`, `github`, `task` and `retry`; `engine` is on runs stored before, and on an internal submit that names none), `initiatedByRef` (what started the run: the schedule, the origin run, the submitting task run, or the user or token that submitted it, stamped by the server), the derived `initiatedByWorkflowRunRef` and `initiatedByName` (a user's display name or a token's name, one lookup per page), and on a scoped retry `retryFrom{scope, nodes}` (workflow run) and `reusedFromRef` on each carried-over task run | `common/model/WorkflowRun.java:67-77`; `workflow/WorkflowService.java:708-729,1289-1319,2420-2432`; `workflow/WorkflowRunService.java:1369-1376,1383-1398`; `common/model/TaskRun.java:60-62` |
| `PUT …/workflowrun/{id}/retry` takes an optional body `{scope: all \| failed \| nodes, nodes: [names], params: [...], labels: {...}}`; no body is `all` | `common/model/WorkflowRunRetryRequest.java:11-24`; `workflow/WorkspaceWorkflowRunControllerV2.java:391-416` |
| A task reference reads as the task's slug form, `<slug>` for a global task and `<workspace>/<slug>` for a workspace task: `taskRef` on task runs, workflow nodes, workflow template tasks, insight task rows and `full` status events, translated in one batch per response. A save naming another workspace's task is `WORKFLOW_INVALID_TASK_REF`. The stored value is the task's id | `workflow/TaskService.java:620-657,665-693`; `workflow/WorkflowRunService.java:180-192`; `workflow/WorkflowService.java:1576-1589,1651-1673`; `workflow/WorkflowRunInsightService.java:341-347`; `event/EventSinkService.java:72-78` |
| A task a dispatcher has claimed shows `attempt`: 1, plus one per requeue for any cause, so a requeued task waiting out its backoff already shows the next one. An approval, a wait or a reused task has none. `attempts` lists the superseded attempts, oldest first, each with `number`, `claimedAt`, `endedAt`, `duration`, `status`, `statusReason`, `statusMessage` and `dispatcherRef`; the task run's own fields are the current attempt | `common/model/TaskRun.java:60-67`, `:75-80`; `common/model/RunAttempt.java:20-27` |
| A workflow run carries `statusReason` beside `statusMessage`, as a task run does: `ConcurrencyLimit` on a run skipped over its workflow's limit, `WorkflowInvalid`, `DeadlineExceeded`, `FinallyFailed` on a succeeded run whose finally task failed, on a run waiting for a slot the limit that holds it (`WorkspaceConcurrencyLimit`, or `ConcurrencyLimit` for its workflow's own), cleared when it is admitted, `QueueExpired` on a run that waited for a slot past the queue's age limit, `SubmitRefused` on the entry a schedule's dropped fire leaves, which never ran; the last two are `cancelled` runs. Absent when the run ended for no cause of its own | `common/model/WorkflowRun.java:59`; `common/model/StatusReason.java:35-44` |
| `POST …/workflow/{name}/submit` and `PUT …/workflowrun/{id}/retry` start the run they create: there is no `start` flag and no route that starts a run; the dispatcher's `PUT /dispatcher/v1/workflowrun/{id}/start` is the dispatcher's report that it provisioned one. Over a concurrency limit, the workspace's `maxConcurrentRuns` or the workflow's own `concurrency.limit`, neither is refused: it answers `200` with the run as it stands, `status` `waiting`, `phase` `pending`, what holds it in `statusReason` and `statusMessage`, and the run starts when it is admitted. `429 QUOTA_EXCEEDED` (1020) on these routes means the month's runs are spent ("Number of runs (executions)"), the month's minutes of task time are ("Cumulative duration this month (minutes)", at or over the limit), the requested workspace is over its size limit ("Requested Workspace size") or the workspace's queue is full ("Queued runs"); the message is "A quota has been exceeded. <which>: <current> / <limit>", for example "Cumulative duration this month (minutes): 612 / 600". Neither monthly quota refuses a run of an unmetered workflow, and a child run is never checked against them | `workflow/WorkspaceWorkflowControllerV2.java:330-369`, `workflow/WorkflowRunService.java:1046-1053,1143-1154`, `workflow/QuotaService.java:416-497` |
| A workspace's `quotas` carry the limits and the usage behind them. Only an administrator or a global token can set them, on a workspace's create or patch, or reset them with `DELETE …/{workspace}/quotas`; anyone else is answered `403 PERMISSION_DENIED` and nothing in the request is written. `maxCumulativeDuration` (minutes of task time a month, absent inherits, `0` unlimited) has `currentCumulativeDuration`, the month's ended runs' minutes, each run rounded up; `currentRunAverageDuration` is over the month's runs that ended. `maxQueuedRuns` (absent on a patch keeps what is stored, `0` unlimited) is the runs that may wait for a slot of the workspace, with `currentQueuedRuns` the runs waiting for one now; a run its own workflow's limit holds counts toward neither, and that queue has no cap. `currentConcurrentRuns` is the runs holding a slot, admitted, running or in their finally tasks, and no longer includes the waiting ones | `workspace/model/Quotas.java:15-27`, `workspace/model/CurrentQuotas.java:8-23`, `workflow/QuotaService.java:326-355` |
| Pause is the derived boolean `paused`, never the timestamp | `common/model/WorkflowRun.java:53-55` |
| `status` (`notstarted, ready, running, waiting, succeeded, failed, invalid, skipped, cancelled, timedout`) is the external field | `common/enums/RunStatus.java:6-16` |
| **Exception:** `phase` (`queued, pending, running, completed`) is serialised on both models; the webapp reads it on both and the list routes filter on it. `queued` is the only position `status` cannot express, and a terminal `status` with `phase` `running` is a run whose graph has ended while its finally tasks run (`execution-model.md`, "Finally tasks") | `common/model/WorkflowRun.java:50`; `common/model/TaskRun.java:44`; read at `client-web/src/Features/WorkflowRun/RunHeader/RunHeader.tsx:114-115` and `client-web/src/Features/WorkflowRun/TaskRunList/TaskRunItem/RunTaskItem.tsx:252`; tripwire `PublicRunModelSerialisationTest.phaseIsStillSerialisedOnThePublicModels` |

A workflow carries `concurrency: {limit, overflow}` (`queue` or `skip`) and a task node `retry: {max, backoff: {type, initial, max}}`
(`fixed` or `exponential`, seconds), both on the YAML and JSON forms and on the canvas the editor saves
(`common/model/WorkflowConcurrency.java:18-19`, `common/model/WorkflowTaskRetry.java:17-18`); a `limit` below 1, a `max` outside 0 to 10 or a
backoff wait below 1 is `400 WORKFLOW_INVALID_REQ` (`workflow/WorkflowService.java:563-596`).

A for-each task appears in a run's task list as one parent `TaskRun` under the task's name plus one item `TaskRun`
per element, named `<name>[<index>]` and carrying `parentRef` (the parent's `id`) and `index` (from 0), which every
other task run lacks (`common/model/TaskRun.java:54-56`). Items keep their own `status`, `statusReason` and logs;
the parent's `foreach` setting stays on the entity. A parent that fails for a for-each cause has `statusReason`
`ItemFailed`, `ForeachItemsInvalid`, `ForeachTooManyItems`, or `ResultsTooLarge` when its combined results exceed
MongoDB's 16 MB document limit (`common/model/StatusReason.java:23,53-55`, `engine/TaskExecutionService.java:828-852`).

`GET …/workspace/{workspace}/taskrun/query` (`workflow/WorkspaceTaskRunControllerV2.java:34`) pages task runs across
runs with the run query's filters, applied to the task run, plus `tasks`: node names, each matching its for-each
items too, and `foreach`: `true` keeps for-each parents only, `false` leaves them out, absent lists both
(`workflow/WorkflowRunService.java:332-391`, the parent being the task run carrying the foreach setting, `:375-376`). It
needs `labels` or `workflowruns`, the two ways task runs are indexed (`migration/_0021__Indexes.java:63,75`), or it is
`400 QUERY_INVALID_FILTERS` (`workflow/WorkflowRunService.java:353-357`). A task run carries its run's labels, and a
run-workflow child its parent's (`engine/DAGUtility.java:286-292`, `engine/TaskExecutionService.java:1385-1396`), so one
label finds a run's task runs and its children's. A row is the public `TaskRun` without `params`, `results`, `spec`,
`annotations` or `statusMessage`, the parts that can carry a secret value (`workflow/WorkflowRunService.java:377-381,426-434`);
a for-each parent's row carries `foreach: true` and never the setting's items (`common/model/TaskRun.java:59`). Rows sort by creation, then id, so pages stay stable (`workflow/WorkflowRunService.java:360`).

## Insights

Three reads under `/api/v2/workspace/{workspace}/insights` (`workflow/WorkspaceInsightsControllerV2.java:45,84,116`) are computed from the runs and task runs the workspace still holds, so a deleted
workflow's runs are not counted; the monthly quotas read the audit trail instead (`workflow/WorkflowRunInsightService.java:70-73`). The period is `[fromDate, toDate)` in epoch milliseconds, default
the last 90 days (`workflow/WorkspaceInsightsControllerV2.java:34`); `labels` is the list filter above. Durations and waits are milliseconds; a percentile over no values is `0`
(`workflow/WorkflowRunInsightService.java:839-848`). The same summary and task breakdown read across workspaces at `GET /api/v2/insights` and `GET /api/v2/insights/tasks` with `workspaces` (names;
absent means every workspace, one that does not exist contributes nothing), and `GET /api/v2/insights/taskruns?workspaces&fromDate&toDate&labels&statuses&phases&tasks&foreach&limit&page` lists task
runs newest first, each row with its `workspace`, identity and lifecycle, never params, results or spec; `labels` is required, as the workspace's task-run query requires a label or a run
(`workflow/InsightsControllerV2.java:54,88,142`, `workflow/WorkflowRunInsightService.java:137,250,357-476`). The three admit `global`, `user` and `session` tokens and then insist the matching grant be `global`, as the audit
routes do; a workspace-scoped grant is `403 PERMISSION_DENIED` (`workflow/InsightsControllerV2.java:81`, `core/security/IdentityService.java:60-70`).

| Read | Returns |
| --- | --- |
| `GET …/insights?fromDate&toDate&workflows&labels&statuses&triggers` | `WorkflowRunInsightSummary` (`workflow/WorkflowRunInsightService.java:121-178`): `totals` and `previous` (the same-length period before `from`) with counts by outcome, `successRate` (succeeded over runs that ended succeeded, failed, timed out or invalid; `null` when none did), p50 and p95 duration over succeeded runs, `maxDuration` over completed runs, p50 and p95 queue wait (start minus creation), `byTrigger`; `daily`, one entry per UTC day, empty days included; `workflows`, one row per workflow with the same counts, p5/p50/p95, the newest run's timeout, the last failure and its run, and the last seven days, worst success rate first; `usage`. `workflows` takes names or ids |
| `GET …/insights/workflow/{workflow}?fromDate&toDate&labels` | `WorkflowRunInsightWorkflowDetail` (`:184-221`): per task name (start and end excluded) run and failure counts and p50/p95 over succeeded task runs, with `totalTokens` and `cost` on a row with `ai` usage; queue-wait percentiles; `retriedRuns`; up to ten `failures` grouped by terminal status, first unsuccessful task and its status message or reason, each with its count and newest run; `usage`. `404 WORKFLOW_INVALID_REFERENCE` for a workflow the workspace does not hold |
| `GET …/insights/tasks?fromDate&toDate&workflows&labels&tasks&types&groupBy&bucket&spanBy&slowest` | `WorkflowRunInsightTasks` (`:232-338`): the completed, not skipped task runs of the period's runs (a for-each task's items, under its name), one row per `groupBy` value (`task`, `type`, `workflow` or `label:<key>`, a task run label such as `boomerang.io/model`) and, with `bucket`, per UTC hour, day or month of the start. Each row: task runs, succeeded, failed (failed, timed out, invalid), cancelled, mean, p50, p95 and max duration over succeeded ones, and `usage`'s sums for its `ai` task runs. `spanBy=label:<key>` adds the count and p50/p95/max of each run-label value's first start to last end. `slowest` (up to 100) lists the slowest task runs. Rows are by bucket, then most task runs; past 1,000, `truncated`. An unknown `groupBy`, `bucket` or `spanBy`, or a `slowest` over 100, is `400 QUERY_INVALID_FILTERS` (`:281-283,1139-1155`) |

`usage` (`common/model/WorkflowRunInsightUsage.java`) sums what the counted runs' `ai` task runs reported:
`aiTaskRuns`, `promptTokens`, `completionTokens`, `totalTokens`, `reasoningTokens`, `cachedPromptTokens` and `cost`,
and the same per `model` result in `byModel`, most tokens first (`workflow/WorkflowRunInsightService.java:654-715`). An
empty or non-numeric result adds nothing, so `cost` is `null` when no task reported one (`:617-642`). A for-each parent,
which holds its items' results as arrays, is left out and its items counted under its name. Every read projects only the fields it needs, and the task view streams one small document per task run (`:579-614`).

## YAML content negotiation

Task definitions are also served and accepted as `application/x-yaml`, by `Accept` and `Content-Type` on the JSON
paths (`workflow/TaskControllerV2.java:66,160,208,253`; `workflow/WorkspaceTaskControllerV2.java:75,195,263,327`),
through a Jackson `YAMLMapper` that writes multi-line strings such as `spec.script` as `|` blocks
(`workflow/config/YamlJacksonHttpMessageConverter.java:11-15`); with no `Accept` header JSON wins
(`workflow/config/YamlConfiguration.java:32-35`). The YAML is a Tekton task whose `boomerang.io/params` annotation
carries each param's other fields, so a read applied back unchanged leaves the task as it was (`workflow/tekton/TektonConverter.java:33-49`).

## Webhook and event endpoints

### Events in

Every route here needs `webhook/action` permission and accepts `session`, `user`, `key` and `global` tokens
(`event/WebhookEventControllerV2.java:81-84`). A rejected request creates no run.

| Route | Body | Workflow resolution |
| --- | --- | --- |
| `POST /api/v2/webhook` (`application/json`) | Raw JSON, passed to the run as its `data` param in plain maps and lists; GitHub (`X-GitHub-Event`, below) and Slack (`x-slack-signature`) payloads branch on their headers | `?ref=`, a workflow id, or with `?workspace=` the workflow's name in that workspace; a body with neither a known header nor `ref` is `400`, and a workflow the caller cannot reach `WORKFLOW_INVALID_REFERENCE` (`event/WebhookEventControllerV2.java:86-145`; `event/WebhookEventService.java:116-146,326-334`) |
| `POST /api/v2/event` | CloudEvents 1.0 in structured mode (`application/cloudevents+json`, attributes in the body) or binary mode (attributes in `ce-*` headers, the body its data), as the `Content-Type` says; a request that is neither is `WORKFLOW_INVALID_REQ` | `?ref=`, a workflow id, or with `?workspace=` its name in that workspace; without `ref`, the first segment of the `subject`, so `/<workflow>/<topic>` names `<workflow>`; with neither, `WORKFLOW_INVALID_REQ`. By id, a caller with no relationship to the workflow gets `PERMISSION_DENIED`; by name, a workflow the caller cannot reach in that workspace is `WORKFLOW_INVALID_REFERENCE` (`event/WebhookEventControllerV2.java:246-285`; `event/WebhookEventService.java:88-114,336-345`) |
| `POST\|GET /api/v2/callback?ref={workflowrun}&topic=&status=&eventId=` | Resumes the run's "Wait For Event" tasks on `topic`; a `POST` body becomes their `data` result | `ref` is the workflow run. `status` ends the tasks `succeeded` (the default) or `failed`, in any case; anything else is refused with `QUERY_INVALID_FILTERS`. An `eventId` makes a repeat of the same callback for that run a no-op for 7 days, the `events_inbox` expiry; without one, each delivery is applied (`event/WebhookEventService.java:295-324`; `workflow/WorkflowRunService.java:1424-1442`; `migration/_0021__Indexes.java:126-130`) |

An event's run params are `event`, its attributes and extensions as CloudEvents JSON writes them, and `data`, its data
(JSON as sent, `text/*` a string, else base64; absent with none), read as `$(params.data.tag)`
(`event/WebhookEventService.java:347-393`). Conditions are JSON paths into the event as sent, data under `data`
(`type`, `data.tag`); a missing field matches nothing (`workflow/WorkflowService.java:1321-1398`).

A GitHub App delivery carries GitHub's `X-Hub-Signature-256` over the `github.webhookSecret` setting, or it is `401`
and starts nothing; the installation in its body, not the caller, picks the workspace
(`event/WebhookEventService.java:168-197`). GitHub's `ping` names no installation and is accepted; an `installation`
event links or unlinks the installation. Any other event is offered to every workflow in the linked workspace, each
submitted on its own, so one that refuses never stops the rest (`workflow/WorkflowService.java:762-805`). A workflow
takes the event when its `github` trigger is on and every condition holds: `events` is the `X-GitHub-Event` name,
`repositories` the repository's name, and any other field a JSON path into the payload; a field with no value matches
nothing (`workflow/WorkflowService.java:1296-1319,1345-1380`). The run's params are `data`, the payload, and `event`,
`{type, id}` from `X-GitHub-Event` and `X-GitHub-Delivery` (`event/WebhookEventService.java:281-293`).

| Delivery | Answer |
| --- | --- |
| Signature missing or wrong | `401`, no body |
| `ping`, an `installation` event, an installation linked to no workspace, or an event no workflow takes | `200`, no body |
| Every workflow that took the event started its run | `200`, no body |
| No run started and a workflow that took the event was refused (a quota, a workflow that cannot run) | The refusal's own status and `RestErrorResponse`, as on the plain webhook route: `429 QUOTA_EXCEEDED` (1020) for a quota. With several refused, the first refusal's code, reason and status, and a `message` that counts them: "No run started: all 2 workflows this delivery matched were refused. The first: …" (`event/WebhookEventService.java:198-241`) |
| Some runs started and other workflows were refused | `200`, no body, and a warning in the log (`:210-219`) |

A workflow whose trigger is off or whose conditions do not hold has not taken the event and is never a refusal. Each
refused workflow is audited as a failed submit, when audit capture is on at `WRITE`: action `SUBMIT`, outcome `FAILED`,
resource type `workflow`, `resourceId` the workflow's name, `payload.errorSummary` the reason and message, and
`payload.detail` `{trigger, event, delivery}` (`event/WebhookEventService.java:243-279`). Deliveries are not
deduplicated: nothing records an `X-GitHub-Delivery` id as seen, so the same delivery sent again starts every workflow
that takes it again. GitHub never retries on its own; a delivery answered outside 2xx shows as failed in the App's
recent deliveries and can be redelivered there or through GitHub's API, and it then starts its run once the quota
allows. A delivery that started some runs is answered `200` for that reason: redelivering it would start those runs a
second time.

### Events out

Every externally visible run status change is POSTed to each configured sink as a structured CloudEvent 1.0
(`application/cloudevents+json`). Egress is off by default (`flow.events.sink.enabled=false`,
`service-core/src/main/resources/application.properties:85`), and while it is off no outbox row is written
(`event/CloudEventsBridge.java:24-27`). Delivery is at-least-once through the outbox, three attempts with backoff and
then dead until replayed (`event/OutboxDispatcher.java:43,74-88`), so a consumer MUST treat duplicates as benign. An
event describes the transition it was recorded for: its subject and `data.status`/`data.phase` are that
transition's, and the rest of `data` is the run as it stands when the event is sent (`:93-115`). A task event is
sent for every task the run executes; the start and end nodes send none, and the run's own event reports its end
(`event/CloudEventsBridge.java:16-19,40-41`). A skipped task, or one admission refuses, completes in one write and
sends one event, as does a run timeout (`engine/TaskExecutionService.java:169-176,231-234,296`, `engine/WorkflowRunStateHelper.java:692-710`).

| Envelope field | Value |
| --- | --- |
| `type` | `io.boomerang.event.status.workflowrun`, `io.boomerang.event.status.taskrun` (`event/enums/EventType.java:10-11`) |
| `source` | `/apis/v1/events` (`event/EventFactory.java:23`) |
| `subject` | `/workflowrun/{id}/status/{status}` or `/taskrun/{id}/status/{status}`, the status the transition reached (`:36-39,61-64`) |
| `id` | the outbox row's id, the same on every delivery of that transition, so a consumer MAY drop an `id` it has handled; not a run id (`:44,69`) |
| `time` | when the transition occurred, not when it was sent (`:47,72`) |
| `initiatorcontext` (extension) | the run's `initiatorContext` label, when set; task events only (`event/model/TaskRunStatusEvent.java:37-40`) |

`flow.events.sink.payload` chooses `data`'s shape (`event/config/EventSinkProperties.java:37`); the envelope is the same either way, and one projection step builds both
(`event/model/RunStatusSummary.java:23-71`), pinned by `service-core/src/test/java/io/boomerang/event/StatusEventPayloadTest.java`.

| `payload` | `data` | Use |
| --- | --- | --- |
| `thin` (default) | Identity and lifecycle only: `id`, `workflowRef`, `workflowRunRef` (task events), `name` and `type` (task events: the node name and task type), `parentRef` and `index` (a for-each item only), `count` (a for-each parent only: the items it fanned out, first on the `running` event the fan-out writes, so absent before it and when the items did not resolve), `status`, `statusReason`, `phase`, `labels`, `creationDate`, `startTime`, `duration`; never `params`, `results` or `annotations`. Absent fields are omitted | A consumer triggers on the event and reads the run back over the API |
| `full` | The whole public `WorkflowRun` / `TaskRun`; a `secret` param's value is `*****`, and scrubbed from results, the status message and annotations | A consumer processes result values without calling back |

A sink is a bare URL in `flow.events.sink.urls` (comma-separated; any secret rides in the query string) or an entry
in `flow.events.sink.destinations[n]` with `url`, `header-name` (default `Authorization`) and `header-value`, the
secret, supplied from the environment, sent only to its own sink and never logged
(`event/config/EventSinkProperties.java:112-130`, `event/EventSinkService.java:117-126`). Prefer the header: a URL
secret is recorded by every proxy and access log on the way. Both lists are delivered to, through the internal
`RestTemplate`, so its proxy routing and timeouts apply (`event/EventSinkService.java:40`). Flow sends the header
verbatim and treats any non-2xx answer as a delivery failure to retry. Every key below is optional and empty means no filter: `types` (`workflowrun`, `taskrun`), `statuses` (a `RunStatus` name, or `terminal` for `succeeded`, `failed`, `cancelled`, `timedout`, `invalid`) and `phases` (a `RunPhase` name), at the top level for every sink and again per destination (a destination with none of its own inherits the top level), plus `labels` (`key=value`, all must match) per destination. An unknown value fails startup naming the key (`event/config/EventSinkProperties.java:49-54,83-100`). `statuses` matches the status as emitted, so a run with finally tasks takes its terminal status while still `running`; `phases=completed` is its true end. A transition no sink's filter wants writes no outbox row, so a filtered event is neither stored nor counted as dead (`event/CloudEventsBridge.java:47,67`). Labels are not on the transition, so they filter at delivery only: a row is posted to the destinations that admit it and one nobody admits is marked sent with nothing posted (`event/EventSinkService.java:102-112`).

## Updating a workflow

A workflow's `name` is its identity within a workspace; `displayName` is free text. Clients that keep workflows in
step with their own definitions MUST update in place and MUST NOT delete and recreate.

| Call | Effect |
| --- | --- |
| `PUT /api/v2/workspace/{workspace}/workflow` | Finds the workflow by `name` (`workflow/WorkflowService.java:640-647`). Found: same workflow, its runs, schedules and versions kept, and a new version added (`:2298-2312`). Not found: created (`:698-701`). Labels and annotations are merged (`:2252-2264`) |
| `PUT …/workflow?replace=true` | Overwrites the latest version in place (`:2279-2286`) and replaces labels and annotations. Runs already made from that version then show the new definition |
| `DELETE /api/v2/workspace/{workspace}/workflow/{name}` | Marks the workflow deleted and removes its schedules, workflow tokens, actions and relationship node at once (`workflow/WorkflowService.java:1083-1113,2498-2510`); once its runs have finished, the watcher hard-deletes them, their task runs, artifacts and the versions (`workflow/WorkflowRetentionService.java:271-311`). The monthly run quota still counts the old runs; Insights does not |

A task node's `taskVersion` is a number or the string `"latest"`, on the workflow, its YAML and the canvas
(`common/model/WorkflowTask.java:64-106`, `workflow/model/CanvasNodeData.java`). A number pins the node to that
version. Left out, the save pins the node to the version that is latest then, as it always has
(`workflow/WorkflowService.java:1957-1963`). `"latest"` makes the node follow the latest: the save checks its params,
their names and their secrets against the latest version and stores no version, every read shows it as `"latest"`,
it is offered no upgrade (`:2835-2846`), and each run takes the version that is latest when it starts
(`engine/DAGUtility.java:278-282`). Any other value is `400 WORKFLOW_INVALID_TASK_REF` naming the node and
`<task>@<value>` (`workflow/WorkflowService.java:1677-1683`). A task run's `taskVersion` is always the number it ran.

Every update without `replace` adds a version, so a client that applies its definitions on start-up SHOULD skip the call when nothing changed, for example by storing a hash of the definition in its
own annotation. A top-level field the workflow model does not carry is ignored, so the response shows exactly what was stored (`common/model/Workflow.java:24`).

Triggers follow the labels' rule: a trigger the update leaves out, or a missing `triggers` block, keeps its stored value (`workflow/WorkflowService.java:658-663,1243-1258,2258-2274`). Turning `schedule` off moves
the workflow's active schedules to `trigger_disabled`, and turning it on moves them back (`:1258-1273`). Every read fills a missing trigger with its default, manual on and the rest off, so responses
carry all five (`workflow/ConvertUtil.java:31,39-48`).

## Partial updates

Admin settings and global parameters are updated by a JSON Merge Patch, sent as `application/merge-patch+json` or
`application/json`: an absent member is unchanged, a `null` member is cleared, any other value replaces it, and a
secured value sent as `*****` keeps the stored one.

| Call | Body | Errors |
| --- | --- | --- |
| `PATCH /api/v2/parameters/{name}` | The members to change, `{"description": "…", "value": "…"}`; `name`, if sent, must match the path, and `hiddenValue` is ignored. Answers the param as a read shows it (`workflow/ParameterService.java:73-106`) | `400 PARAMS_INVALID_REQ` (a rename, or a body that is not an object); `404 PARAMS_INVALID_REFERENCE` |
| `PATCH /api/v2/settings` | `{"<group>": {"<key>": value}}`, values strings, numbers or booleans. Answers every setting (`core/SettingsService.java:73-104`) | `400 SETTINGS_INVALID_KEY` (1030) for an unknown group or key, or a value that is not a scalar; nothing is written |

A `null` here clears, whereas on a full-replace `PUT` (workflows, catalogue tasks, schedules) a secret sent as `null`
keeps the stored value, because there a missing member and a `null` member cannot be told apart.

## Labels and annotations

`labels` are a `Map<String,String>` and `annotations` a `Map<String,Object>` (`common/model/Workflow.java:53-54`,
`common/model/WorkflowRun.java:42-43`). Keys under `boomerang.io/` are the server's; every other key is the
client's, free-form, and MAY carry a `prefix/name` form. A dot in a label key is stored as `#`. Label updates differ
by resource: `PATCH /workspace/{workspace}` replaces the whole map (`workspace/WorkspaceService.java:342-346`), while `PUT /workflow` merges unless `replace=true`.

| Aspect | Rule | Where |
| --- | --- | --- |
| Reserved annotations | `boomerang.io/generation` and `boomerang.io/kind` are overwritten on every save; `boomerang.io/position` is a task's canvas position; a run annotation under `boomerang.io/` that a submit or start sends is dropped | `workflow/WorkflowService.java:852-858,1504,1837-1838,2276-2277,2435-2436`; `workflow/TaskService.java:718-719,806-807`; `workflow/WorkflowRunService.java:891-898` |
| Server labels | `boomerang.io/model` on an `ai` task run: its resolved `model` param, set at admission unless that param is a secret. `boomerang.io/item` on every item task run of a for-each, and on a child run a for-each run-workflow task started and so on its task runs: the item, when it is text that carries no secret. The engine never reads either; they exist to filter and group on | `common/model/ServerLabel.java:6-18`; `engine/TaskExecutionService.java:254-264,904-913,1385-1396`; `engine/ParameterManager.java:345` |
| Reserved labels | A label under `boomerang.io/` that a client sends is dropped: on submit, start and retry, from the workflow's labels when a run copies them, and from a node's or task's labels when a task run copies them | `workflow/WorkflowService.java:858,2378`; `workflow/WorkflowRunService.java:893-895,1092`; `engine/DAGUtility.java:288-291` |

## Parameter model

Definitions declare parameters as `AbstractParam`, a form field the editor renders (`name`, `type` as a field type
such as `text` or `password`, `label`, `default`, `options`, `required`, ...; `common/model/AbstractParam.java:20-45`);
runtime values are `RunParam` (`name`, `value`, `type`; `common/model/RunParam.java:12-18`). A `RunParam`'s `type` is
`string`, `array`, `object` or `secret`, and absent means `string` (`common/enums/ParamType.java:5-16`); an unknown
value is `400 PARAM_INVALID_TYPE` (1216) (`core/RestExceptionHandler.java:98-116`), and a `secret` whose value is not
a string `400 PARAM_SECRET_NOT_STRING` (1217) (`workflow/WorkflowService.java:2447-2459`). A workflow param whose `type` names no field type is the same `400` at save (`:1885,2030-2049`), and one with no type, or one stored before that check, runs as `string` (`common/util/ParameterUtil.java:338-345`).

| Object | Field | Element type |
| --- | --- | --- |
| `Workflow.params`, `Task.spec.params`, `Workspace.parameters` | definitions | `AbstractParam` (`common/model/Workflow.java:61`, `common/model/TaskSpec.java:18`, `workspace/model/Workspace.java:26`) |
| `WorkflowTask.params`, `WorkflowRun.params`, `TaskRun.params` | values | `RunParam` (`common/model/WorkflowTask.java:44`, `common/model/WorkflowRun.java:82`, `common/model/TaskRun.java:39`) |
| `WorkflowCanvas.config` | the workflow's `params`, under the compose routes' name | `AbstractParam` (`workflow/model/WorkflowCanvas.java:32`; mapped at `workflow/WorkflowService.java:1414,1488`) |

Every secret, on a run, a definition, a schedule, a global or workspace parameter or a secured setting, reads as
`*****` when set and as nothing when unset; a value that is exactly one Flow reference reads as written
(`common/util/DataAdapterUtil.java:169-178`). A client that sends back `*****`, `null` or no value keeps the stored
secret, `""` clears it, and any other value replaces it (`:127-137`). A run request that sends no value, or `*****`
for a secret, leaves the declared default in place (`common/util/ParameterUtil.java:210-232`). The dispatcher claim
carries the real value (`parameters.md`, "Sensitive parameters").

A workflow task, and a canvas node's `data`, MAY carry `foreach: { "items": … }`: a JSON array literal or one
whole-value reference such as `"$(tasks.stage.results.batches)"` (`common/model/WorkflowTask.java:51`,
`workflow/model/CanvasNodeData.java:22`). Each item gets the `RunParam`s `item` and `index`; after the task,
`$(tasks.<name>.results.<result>)` is a JSON array in item order, `null` for an item that did not succeed
(`engine/TaskExecutionService.java:976-1021`). Save refuses with `WORKFLOW_INVALID_TASK_FOREACH` (1213) items neither an
array nor one reference, a literal array over `max.foreach.items` (default 256), a task type other than those a
dispatcher runs and `runworkflow`, and a task declaring `item` or `index`; and with `WORKFLOW_INVALID_TASK_NAME` (1214)
a name ending in `[<digits>]`, the item form (`workflow/WorkflowService.java:150-164,1919-1928,2160-2196`; `engine/TaskExecutionService.java:92-99`).

## How the webapp calls the API

The browser never calls `/api/*`: a React Router `loader` or `action` calls it server-side through `serverFetch`,
which targets `CORE_SERVICE_INTERNAL_ORIGIN`, forwards the session `Cookie` and rewrites `/api/...` to `/api/v2/...`
(`client-web/src/Config/serverFetch.ts:34-36,77,80-88`). Binary or streamed reads go through the webapp's `/res/*`
routes (`client-web/src/Config/resourceRoutes.ts:19-44`). `PRODUCT_SERVICE_ENV_URL` (default `/api`) only builds URLs
the webapp displays, such as the webhook trigger URL (`client-web/src/Config/servicesConfig.ts:18-21`). The webapp's server
on `:3000` is the one browser-facing origin; `service-core` on `:7700` stays open to integrations, the dispatcher and direct use (`docker-compose.yml:188-194,234-256`).
