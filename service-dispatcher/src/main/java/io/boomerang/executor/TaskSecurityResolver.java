package io.boomerang.executor;

import io.boomerang.dispatcher.sdk.model.TaskEnvVar;
import io.boomerang.dispatcher.sdk.model.TaskRun;
import io.fabric8.kubernetes.api.model.AppArmorProfileBuilder;
import io.fabric8.kubernetes.api.model.CapabilitiesBuilder;
import io.fabric8.kubernetes.api.model.EmptyDirVolumeSource;
import io.fabric8.kubernetes.api.model.PodSecurityContext;
import io.fabric8.kubernetes.api.model.PodSecurityContextBuilder;
import io.fabric8.kubernetes.api.model.SecurityContext;
import io.fabric8.kubernetes.api.model.SecurityContextBuilder;
import io.fabric8.kubernetes.api.model.Volume;
import io.fabric8.kubernetes.api.model.VolumeBuilder;
import io.fabric8.kubernetes.api.model.VolumeMount;
import io.fabric8.kubernetes.api.model.VolumeMountBuilder;
import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * Decides the privilege every Task pod runs with. Each {@link TaskExecutor} asks this instead of
 * building security contexts itself, so a task gets the same confinement on Tekton, Kubernetes
 * Jobs and any later runtime.
 *
 * <p>A restricted task (the default) runs as uid and gid 2000, never as root, with no privilege
 * escalation, every capability dropped and the runtime's default seccomp profile, and gets a
 * writable {@code /tmp} and {@code HOME=/tmp}. An elevated task keeps the image's own user and may
 * escalate, in the one way {@code dispatcher.tasks.elevated.mode} names: {@code sandbox} runs it
 * under {@code dispatcher.tasks.elevated.runtimeClassName}, {@code container} runs it in a plain
 * container with seccomp and AppArmor unconfined, and {@code deny} (the default) refuses it. No
 * mode is ever privileged.
 */
@Component
public class TaskSecurityResolver {

  public static final String DENY = "deny";
  public static final String CONTAINER = "container";
  public static final String SANDBOX = "sandbox";

  static final long ID = 2000L;
  static final String TMP_NAME = "task-tmp";

  @Value("${dispatcher.tasks.elevated.mode:deny}")
  private String mode = DENY;

  @Value("${dispatcher.tasks.elevated.runtimeClassName:}")
  private String elevatedRuntimeClassName = "";

  @Value("${dispatcher.tasks.runtimeClassName:}")
  private String runtimeClassName = "";

  /** Refuse to start on an unknown mode, or on {@code sandbox} with no runtime class. */
  @PostConstruct
  void validate() {
    if (!List.of(DENY, CONTAINER, SANDBOX).contains(mode)) {
      throw new IllegalStateException(
          "dispatcher.tasks.elevated.mode must be deny, container or sandbox, not '" + mode + "'");
    }
    if (SANDBOX.equals(mode) && !StringUtils.hasText(elevatedRuntimeClassName)) {
      throw new IllegalStateException(
          "dispatcher.tasks.elevated.mode is sandbox, so dispatcher.tasks.elevated.runtimeClassName"
              + " must name the RuntimeClass elevated tasks run under");
    }
  }

  /** Whether the task asks to run elevated and this dispatcher refuses that. */
  public boolean refused(TaskRun task) {
    return task.getSpec() != null && task.getSpec().elevated() && DENY.equals(mode);
  }

  /**
   * The security settings for the task's pod. Call only for a task that is not {@link #refused}.
   */
  public TaskSecurity resolve(TaskRun task) {
    boolean elevated = task.getSpec() != null && task.getSpec().elevated();
    String runtimeClass =
        (elevated && SANDBOX.equals(mode))
            ? elevatedRuntimeClassName.trim()
            : (StringUtils.hasText(runtimeClassName) ? runtimeClassName.trim() : null);
    String isolation = (runtimeClass != null) ? SANDBOX : CONTAINER;
    if (!elevated) {
      return new TaskSecurity(
          new PodSecurityContextBuilder()
              .withRunAsUser(ID)
              .withRunAsGroup(ID)
              .withRunAsNonRoot(true)
              .withFsGroup(ID)
              .withNewSeccompProfile()
              .withType("RuntimeDefault")
              .endSeccompProfile()
              .build(),
          new SecurityContextBuilder()
              .withAllowPrivilegeEscalation(false)
              .withCapabilities(new CapabilitiesBuilder().withDrop("ALL").build())
              .build(),
          runtimeClass,
          isolation,
          new VolumeBuilder()
              .withName(TMP_NAME)
              .withEmptyDir(new EmptyDirVolumeSource())
              .build(),
          new VolumeMountBuilder().withName(TMP_NAME).withMountPath("/tmp").build());
    }
    SecurityContextBuilder container = new SecurityContextBuilder().withAllowPrivilegeEscalation(true);
    if (CONTAINER.equals(mode)) {
      container
          .withNewSeccompProfile()
          .withType("Unconfined")
          .endSeccompProfile()
          .withAppArmorProfile(new AppArmorProfileBuilder().withType("Unconfined").build());
    }
    return new TaskSecurity(
        new PodSecurityContextBuilder().withFsGroup(ID).build(),
        container.build(),
        runtimeClass,
        isolation,
        null,
        null);
  }

  /**
   * What a pod gets for its security profile: the contexts, the RuntimeClass (null for none), the
   * isolation it reports to the engine, and for a restricted task a writable {@code /tmp}.
   */
  public record TaskSecurity(
      PodSecurityContext pod,
      SecurityContext container,
      String runtimeClassName,
      String isolation,
      Volume tmpVolume,
      VolumeMount tmpMount) {

    /** The task's environment with the defaults this profile needs ahead of it, so the task wins. */
    public List<TaskEnvVar> environment(List<TaskEnvVar> taskEnvironment) {
      List<TaskEnvVar> environment = new ArrayList<>();
      if (tmpVolume != null) {
        environment.add(new TaskEnvVar("HOME", "/tmp"));
      }
      if (taskEnvironment != null) {
        environment.addAll(taskEnvironment);
      }
      return environment;
    }

    /** Add the {@code /tmp} volume and mount a restricted task needs; elevated adds nothing. */
    public void addTmp(List<Volume> volumes, List<VolumeMount> mounts) {
      if (tmpVolume != null) {
        volumes.add(tmpVolume);
        mounts.add(tmpMount);
      }
    }
  }
}
