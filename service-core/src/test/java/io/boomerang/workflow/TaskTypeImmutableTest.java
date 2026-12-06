package io.boomerang.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.boomerang.common.entity.TaskEntity;
import io.boomerang.common.entity.TaskRevisionEntity;
import io.boomerang.common.enums.TaskType;
import io.boomerang.common.error.BoomerangException;
import io.boomerang.common.model.Task;
import io.boomerang.core.RelationshipService;
import io.boomerang.core.UserService;
import io.boomerang.core.security.IdentityService;
import io.boomerang.engine.repository.TaskRunRepository;
import io.boomerang.workflow.repository.TaskRepository;
import io.boomerang.workflow.repository.TaskRevisionRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.mongodb.core.MongoTemplate;

/**
 * A Task's type is fixed: an apply that sends a different type is refused with 409 and saves
 * nothing, where it used to save a new version and keep the old type, so the next workflow apply
 * failed on the mismatch. An apply that sends the same type, or none (the Tekton format), saves a
 * new version as before.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TaskTypeImmutableTest {

  private static final String TASK_ID = "task-1";
  private static final String NAME = "file-parse";

  @Mock private TaskRepository taskRepository;
  @Mock private TaskRevisionRepository taskRevisionRepository;
  @Mock private TaskRunRepository taskRunRepository;
  @Mock private MongoTemplate mongoTemplate;
  @Mock private RelationshipService relationshipService;
  @Mock private IdentityService identityService;
  @Mock private UserService userService;

  private TaskService taskService;

  @BeforeEach
  void setUp() {
    taskService =
        new TaskService(
            taskRepository,
            taskRevisionRepository,
            taskRunRepository,
            mongoTemplate,
            relationshipService,
            identityService,
            userService);
    TaskEntity stored = new TaskEntity();
    stored.setId(TASK_ID);
    stored.setName(NAME);
    stored.setType(TaskType.generic);
    when(taskRepository.findById(TASK_ID)).thenReturn(Optional.of(stored));
    TaskRevisionEntity latest = new TaskRevisionEntity();
    latest.setParentRef(TASK_ID);
    latest.setVersion(1);
    when(taskRevisionRepository.findByParentRefAndLatestVersion(TASK_ID))
        .thenReturn(Optional.of(latest));
    when(taskRepository.save(any(TaskEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
    when(taskRevisionRepository.save(any(TaskRevisionEntity.class)))
        .thenAnswer(invocation -> invocation.getArgument(0));
  }

  @Test
  void aChangedTypeIsRefusedAndNothingIsSaved() {
    assertThatThrownBy(() -> taskService.apply(request(TaskType.ai), false))
        .isInstanceOfSatisfying(
            BoomerangException.class,
            ex -> {
              assertThat(ex.getReason()).isEqualTo("TASK_TYPE_IMMUTABLE");
              assertThat(ex.getStatus().value()).isEqualTo(409);
            });
    verify(taskRepository, never()).save(any(TaskEntity.class));
    verify(taskRevisionRepository, never()).save(any(TaskRevisionEntity.class));
  }

  @Test
  void theSameTypeSavesANewVersion() {
    Task applied = taskService.apply(request(TaskType.generic), false);

    assertThat(applied.getType()).isEqualTo(TaskType.generic);
    assertThat(applied.getVersion()).isEqualTo(2);
  }

  @Test
  void noTypeKeepsTheStoredOne() {
    Task applied = taskService.apply(request(null), false);

    assertThat(applied.getType()).isEqualTo(TaskType.generic);
    assertThat(applied.getVersion()).isEqualTo(2);
  }

  private static Task request(TaskType type) {
    Task task = new Task();
    task.setId(TASK_ID);
    task.setName(NAME);
    task.setType(type);
    return task;
  }
}
