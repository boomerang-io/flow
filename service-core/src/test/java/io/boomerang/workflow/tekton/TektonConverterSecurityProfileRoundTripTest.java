package io.boomerang.workflow.tekton;

import static org.assertj.core.api.Assertions.assertThat;

import io.boomerang.common.enums.SecurityProfile;
import io.boomerang.common.model.Task;
import org.junit.jupiter.api.Test;

/**
 * A Task's privilege survives the Tekton YAML round trip: Tekton has no field for it, so it rides
 * in the {@code boomerang.io/securityProfile} annotation and is read back into the typed field. A
 * restricted task, or one naming no profile, carries no annotation; an unknown value leaves the
 * task restricted.
 */
class TektonConverterSecurityProfileRoundTripTest {

  @Test
  void anElevatedTaskStaysElevatedThroughTekton() {
    Task task = task(SecurityProfile.elevated);

    TektonTask tektonTask = TektonConverter.convertTaskTemplateToTektonTask(task);
    assertThat(tektonTask.getMetadata().getAnnotations())
        .containsEntry("boomerang.io/securityProfile", "elevated");

    Task restored = TektonConverter.convertTektonTaskToTaskTemplate(tektonTask);

    assertThat(restored.getSpec().getSecurityProfile()).isEqualTo(SecurityProfile.elevated);
    assertThat(restored.getAnnotations()).doesNotContainKey("boomerang.io/securityProfile");
  }

  @Test
  void aTaskNamingNoProfileCarriesNoAnnotation() {
    TektonTask tektonTask = TektonConverter.convertTaskTemplateToTektonTask(task(null));

    assertThat(tektonTask.getMetadata().getAnnotations())
        .doesNotContainKey("boomerang.io/securityProfile");
    assertThat(TektonConverter.convertTektonTaskToTaskTemplate(tektonTask).getSpec().getSecurityProfile())
        .isNull();
  }

  @Test
  void anUnknownValueLeavesTheTaskRestricted() {
    TektonTask tektonTask = TektonConverter.convertTaskTemplateToTektonTask(task(null));
    tektonTask.getMetadata().getAnnotations().put("boomerang.io/securityProfile", "root");

    assertThat(TektonConverter.convertTektonTaskToTaskTemplate(tektonTask).getSpec().getSecurityProfile())
        .isNull();
  }

  private static Task task(SecurityProfile profile) {
    Task task = new Task();
    task.setName("build-image");
    task.getSpec().setImage("moby/buildkit:rootless");
    task.getSpec().setSecurityProfile(profile);
    return task;
  }
}
