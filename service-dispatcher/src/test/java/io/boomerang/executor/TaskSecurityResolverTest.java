package io.boomerang.executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.boomerang.dispatcher.sdk.model.TaskEnvVar;
import io.boomerang.dispatcher.sdk.model.TaskRun;
import io.boomerang.dispatcher.sdk.model.TaskRunSpec;
import io.boomerang.executor.TaskSecurityResolver.TaskSecurity;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * What a task pod runs with: restricted by default, and for an elevated task only what {@code
 * dispatcher.tasks.elevated.mode} allows - never privileged.
 */
class TaskSecurityResolverTest {

  private static TaskSecurityResolver resolver(String mode, String elevatedClass, String allClass) {
    TaskSecurityResolver resolver = new TaskSecurityResolver();
    ReflectionTestUtils.setField(resolver, "mode", mode);
    ReflectionTestUtils.setField(resolver, "elevatedRuntimeClassName", elevatedClass);
    ReflectionTestUtils.setField(resolver, "runtimeClassName", allClass);
    return resolver;
  }

  private static TaskRun task(String profile) {
    TaskRun task = new TaskRun();
    TaskRunSpec spec = new TaskRunSpec();
    spec.setSecurityProfile(profile);
    task.setSpec(spec);
    return task;
  }

  @Test
  void aRestrictedTaskRunsAsNonRootWithNoEscalationNoCapabilitiesAndAWritableTmp() {
    for (String profile : new String[] {null, "restricted"}) {
      TaskSecurity security = resolver("deny", "", "").resolve(task(profile));

      assertEquals(2000L, security.pod().getRunAsUser());
      assertEquals(2000L, security.pod().getRunAsGroup());
      assertEquals(2000L, security.pod().getFsGroup());
      assertTrue(security.pod().getRunAsNonRoot());
      assertEquals("RuntimeDefault", security.pod().getSeccompProfile().getType());
      assertFalse(security.container().getAllowPrivilegeEscalation());
      assertEquals(List.of("ALL"), security.container().getCapabilities().getDrop());
      assertNull(security.container().getPrivileged());
      assertEquals("/tmp", security.tmpMount().getMountPath());
      assertTrue(security.tmpVolume().getName().equals(security.tmpMount().getName()));
      assertEquals("container", security.isolation());
      assertNull(security.runtimeClassName());
    }
  }

  @Test
  void aTaskDefinedHomeWinsOverTheRestrictedDefault() {
    TaskSecurity security = resolver("deny", "", "").resolve(task(null));

    List<TaskEnvVar> environment =
        security.environment(List.of(new TaskEnvVar("HOME", "/home/me")));

    assertEquals("HOME", environment.get(0).getName());
    assertEquals("/tmp", environment.get(0).getValue());
    assertEquals("/home/me", environment.get(1).getValue());
  }

  @Test
  void anElevatedSandboxTaskRunsUnderTheElevatedClassWithNoUserOrPrivilege() {
    TaskSecurity security = resolver("sandbox", "kata", "gvisor").resolve(task("elevated"));

    assertEquals("kata", security.runtimeClassName());
    assertEquals("sandbox", security.isolation());
    assertEquals(2000L, security.pod().getFsGroup());
    assertNull(security.pod().getRunAsUser());
    assertTrue(security.container().getAllowPrivilegeEscalation());
    assertNull(security.container().getPrivileged());
    assertNull(security.tmpVolume());
    assertEquals(List.of(), security.environment(List.of()));
  }

  @Test
  void anElevatedContainerTaskRunsUnconfinedButNeverPrivileged() {
    TaskSecurity security = resolver("container", "", "").resolve(task("elevated"));

    assertEquals("container", security.isolation());
    assertNull(security.runtimeClassName());
    assertEquals(2000L, security.pod().getFsGroup());
    assertTrue(security.container().getAllowPrivilegeEscalation());
    assertEquals("Unconfined", security.container().getSeccompProfile().getType());
    assertEquals("Unconfined", security.container().getAppArmorProfile().getType());
    assertNull(security.container().getPrivileged());
  }

  @Test
  void anElevatedTaskIsRefusedOnlyInDenyMode() {
    assertTrue(resolver("deny", "", "").refused(task("elevated")));
    assertFalse(resolver("deny", "", "").refused(task(null)));
    assertFalse(resolver("container", "", "").refused(task("elevated")));
  }

  @Test
  void theAllPodsRuntimeClassStillMakesARestrictedTaskASandbox() {
    TaskSecurity security = resolver("deny", "", "gvisor").resolve(task(null));

    assertEquals("gvisor", security.runtimeClassName());
    assertEquals("sandbox", security.isolation());
  }

  @Test
  void sandboxModeWithoutARuntimeClassRefusesToStart() {
    IllegalStateException failure =
        assertThrows(IllegalStateException.class, () -> resolver("sandbox", " ", "").validate());

    assertTrue(failure.getMessage().contains("dispatcher.tasks.elevated.runtimeClassName"));
  }

  @Test
  void anUnknownModeRefusesToStart() {
    assertThrows(IllegalStateException.class, () -> resolver("yolo", "", "").validate());
    resolver("sandbox", "kata", "").validate();
    resolver("container", "", "").validate();
    resolver("deny", "", "").validate();
  }
}
