package io.boomerang.flow.sdk.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * One task's run inside a workflow run. {@code parentRef} and {@code index} are set on an item of
 * a for-each task and {@code foreach} is {@code true} on its parent, the run that stands for the
 * items and never runs itself; {@code reusedFromRef} on a task a scoped retry carried over instead of running;
 * {@code attempt} counts the dispatcher's attempts, absent on a task no dispatcher claimed, and
 * {@code attempts} lists the ones a requeue superseded, oldest first; {@code isolation} is where its
 * pod ran, {@code sandbox} or {@code container}, as its dispatcher reported. A row
 * from {@code TaskRuns.query} leaves out params, results, spec, annotations and the status
 * message.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TaskRun(
    String id,
    TaskType type,
    String name,
    Map<String, String> labels,
    Map<String, Object> annotations,
    Instant creationDate,
    Instant startTime,
    Long duration,
    Long timeout,
    List<RunParam> params,
    List<RunResult> results,
    WorkflowWorkspace workspace,
    TaskRunSpec spec,
    RunStatus status,
    RunPhase phase,
    String statusMessage,
    String statusReason,
    String taskRef,
    Integer taskVersion,
    String workflowRef,
    String workflowRevisionRef,
    String workflowRunRef,
    String workflowName,
    String parentRef,
    Integer index,
    String reusedFromRef,
    Integer attempt,
    List<RunAttempt> attempts,
    Boolean foreach,
    String isolation) {

  // Params and the spec are left out: either may carry a secret.
  @Override
  public String toString() {
    return "TaskRun[id="
        + id
        + ", name="
        + name
        + ", type="
        + type
        + ", status="
        + status
        + ", phase="
        + phase
        + "]";
  }
}
