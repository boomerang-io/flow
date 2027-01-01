package io.boomerang.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.boomerang.common.entity.TaskRunEntity;
import io.boomerang.common.entity.WorkflowRevisionEntity;
import io.boomerang.common.enums.RunPhase;
import io.boomerang.common.enums.RunStatus;
import io.boomerang.common.enums.SecurityProfile;
import io.boomerang.common.enums.TaskType;
import io.boomerang.common.model.DispatcherRegistrationRequest;
import io.boomerang.common.model.Task;
import io.boomerang.common.model.TaskRun;
import io.boomerang.common.model.TaskRunStartRequest;
import io.boomerang.common.model.Workflow;
import io.boomerang.common.model.WorkflowSubmitRequest;
import io.boomerang.common.model.WorkflowTask;
import io.boomerang.common.model.WorkflowTaskDependency;
import io.boomerang.common.model.WorkflowTrigger;
import io.boomerang.core.model.Token;
import io.boomerang.dispatcher.DispatcherService;
import io.boomerang.workflow.WorkflowRunService;
import io.boomerang.workflow.WorkflowService;
import io.boomerang.workflow.repository.WorkflowRevisionRepository;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * A TaskRun runs with its task's default privilege unless its node raises it: a node saying {@code
 * elevated: true} runs elevated and records who elevated it, a task defaulting to elevated runs
 * elevated whatever its node says, and everything else runs restricted. The dispatcher receives the
 * effective profile on its claim and reports back where the pod ran.
 */
class TaskSecurityProfileTest extends AbstractEngineIntegrationTest {

  @Autowired private WorkflowService workflowService;
  @Autowired private WorkflowRunService workflowRunService;
  @Autowired private DispatcherService dispatcherService;
  @Autowired private WorkflowRevisionRepository workflowRevisionRepository;

  @Test
  void aTaskWithNoProfileOnANodeSayingNothingRunsRestricted() {
    String workflowId = createWorkflow("profile-default", node(template(null), null));

    TaskRunEntity taskRun = awaitEcho(workflowId);

    assertEquals(SecurityProfile.restricted, taskRun.getSpec().getSecurityProfile());
    assertNull(taskRun.getSpec().getElevatedBy(), "nothing was elevated");
  }

  @Test
  void aNodeSayingElevatedRaisesARestrictedTaskAndRecordsWhoDidIt() {
    callerNamed("first-editor");
    WorkflowTask echo = node(template(SecurityProfile.restricted), true);
    echo.setElevatedBy("mallory");
    String workflowId = createWorkflow("profile-node-raises", echo);

    TaskRunEntity taskRun = awaitEcho(workflowId);

    assertEquals(SecurityProfile.elevated, taskRun.getSpec().getSecurityProfile());
    assertEquals(
        "first-editor",
        taskRun.getSpec().getElevatedBy(),
        "the caller who saved the node elevated is recorded; a value in the request is ignored");
  }

  /** A later save by someone else keeps who first elevated the node. */
  @Test
  void aLaterSaveKeepsWhoFirstElevatedTheNode() {
    callerNamed("first-editor");
    String workflowId =
        createWorkflow("profile-kept", node(template(SecurityProfile.restricted), true));

    callerNamed("second-editor");
    Workflow saved = workflowService.get(workflowId, Optional.empty(), true).getBody();
    saved.setDescription("a later edit that changes nothing about the node");
    saved.getChangelog().setAuthor("mallory");
    workflowService.apply(saved, false);

    assertEquals("first-editor", awaitEcho(workflowId).getSpec().getElevatedBy());
  }

  // The test identity is a global token; a named one is recorded by its name.
  private static void callerNamed(String name) {
    Token token =
        (Token) org.springframework.security.core.context.SecurityContextHolder.getContext()
            .getAuthentication()
            .getDetails();
    token.setName(name);
  }

  @Test
  void aTaskDefaultingToElevatedRunsElevatedWhateverItsNodeSays() {
    String workflowId =
        createWorkflow("profile-task-default", node(template(SecurityProfile.elevated), false));

    TaskRunEntity taskRun = awaitEcho(workflowId);

    assertEquals(
        SecurityProfile.elevated,
        taskRun.getSpec().getSecurityProfile(),
        "a node cannot lower its task's default");
    assertNull(taskRun.getSpec().getElevatedBy(), "the task's own default elevated it, not a node");
  }

  @Test
  void theClaimCarriesTheProfileAndTheStartRecordsWhereThePodRan() {
    String workflowId = createWorkflow("profile-claim", node(template(null), true));
    String taskRunId = awaitEcho(workflowId).getId();

    String dispatcherId =
        dispatcherService.register(
            new DispatcherRegistrationRequest(
                "profile-zone", "profile-zone.local", List.of("template")));
    List<TaskRun> queue =
        dispatcherService.getTaskQueue(dispatcherId, null, null, null, null).getBody();
    assertNotNull(queue);
    TaskRun claimed =
        queue.stream().filter(t -> taskRunId.equals(t.getId())).findFirst().orElseThrow();
    assertEquals(SecurityProfile.elevated, claimed.getSpec().getSecurityProfile());

    TaskRunStartRequest start = new TaskRunStartRequest();
    start.setDispatcherRef(dispatcherId);
    start.setIsolation("sandbox");
    dispatcherService.startTaskRun(taskRunId, Optional.of(start));

    assertEquals("sandbox", taskRunRepository.findById(taskRunId).orElseThrow().getIsolation());
  }

  /** A task spec cannot smuggle the fields in as unknown keys: only the engine sets them. */
  @Test
  void aTaskSpecCannotSetWhoElevatedOrTheProfileThroughUnknownKeys() {
    Task template = new Task();
    template.setName("profile-smuggle-" + System.nanoTime());
    template.setType(TaskType.template);
    template.getSpec().setImage("busybox:latest");
    template.getSpec().setCommand(List.of("echo"));
    template.getSpec().setAdditionalProperty("elevatedBy", "mallory");
    String templateId = taskService.create(template).getId();
    String workflowId = createWorkflow("profile-smuggle", node(templateId, null));

    TaskRunEntity taskRun = awaitEcho(workflowId);

    assertEquals(SecurityProfile.restricted, taskRun.getSpec().getSecurityProfile());
    assertNull(taskRun.getSpec().getElevatedBy());
    assertNull(taskRun.getSpec().getAdditionalProperties().get("elevatedBy"));
  }

  @Test
  void anIsolationTheContractDoesNotNameIsNotRecorded() {
    String workflowId = createWorkflow("profile-bad-isolation", node(template(null), null));
    String taskRunId = awaitEcho(workflowId).getId();
    String dispatcherId =
        dispatcherService.register(
            new DispatcherRegistrationRequest(
                "profile-zone-2", "profile-zone-2.local", List.of("template")));
    dispatcherService.getTaskQueue(dispatcherId, null, null, null, null);

    TaskRunStartRequest start = new TaskRunStartRequest();
    start.setDispatcherRef(dispatcherId);
    start.setIsolation("vm-ish");
    dispatcherService.startTaskRun(taskRunId, Optional.of(start));

    assertNull(taskRunRepository.findById(taskRunId).orElseThrow().getIsolation());
  }

  /** The workflow's YAML form carries the node's flag, and an absent key means not raised. */
  @Test
  void yamlCarriesTheNodeFlag() {
    YAMLMapper mapper = new YAMLMapper();
    assertNull(mapper.readValue("name: echo\ntype: template\n", WorkflowTask.class).getElevated());
    assertEquals(
        Boolean.TRUE,
        mapper
            .readValue("name: echo\ntype: template\nelevated: true\n", WorkflowTask.class)
            .getElevated());
  }

  private String template(SecurityProfile profile) {
    Task template = new Task();
    template.setName("profile-echo-" + System.nanoTime());
    template.setType(TaskType.template);
    template.getSpec().setImage("busybox:latest");
    template.getSpec().setCommand(List.of("echo"));
    template.getSpec().setSecurityProfile(profile);
    return taskService.create(template).getId();
  }

  private String createWorkflow(String name, WorkflowTask echo) {
    Workflow workflow = new Workflow();
    workflow.setName(name);
    // A later apply sets the manual trigger on what the create stored.
    workflow.setTriggers(new WorkflowTrigger());
    workflow.setTasks(
        List.of(
            node("start", TaskType.start, null, null),
            echo,
            node("end", TaskType.end, null, "echo")));
    return workflowService.create(workflow, false).getBody().getId();
  }

  private TaskRunEntity awaitEcho(String workflowId) {
    String wfRunId = workflowService.submit(workflowId, new WorkflowSubmitRequest(), false).getId();
    workflowRunService.start(wfRunId, Optional.empty());
    awaitEngine("echo TaskRun claimable")
        .untilAsserted(
            () -> {
              TaskRunEntity taskRun =
                  taskRunRepository.findFirstByNameAndWorkflowRunRef("echo", wfRunId).orElseThrow();
              assertEquals(RunStatus.ready, taskRun.getStatus());
              assertEquals(RunPhase.pending, taskRun.getPhase());
            });
    return taskRunRepository.findFirstByNameAndWorkflowRunRef("echo", wfRunId).orElseThrow();
  }

  private static WorkflowTask node(String taskRef, Boolean elevated) {
    WorkflowTask echo = node("echo", TaskType.template, taskRef, "start");
    echo.setElevated(elevated);
    return echo;
  }

  private static WorkflowTask node(String name, TaskType type, String taskRef, String dependsOn) {
    WorkflowTask task = new WorkflowTask();
    task.setName(name);
    task.setType(type);
    task.setTaskRef(taskRef);
    if (dependsOn != null) {
      WorkflowTaskDependency dependency = new WorkflowTaskDependency();
      dependency.setTaskRef(dependsOn);
      task.setDependencies(new LinkedList<>(List.of(dependency)));
    }
    return task;
  }
}
