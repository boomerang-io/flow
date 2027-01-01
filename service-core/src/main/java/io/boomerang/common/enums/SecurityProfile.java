package io.boomerang.common.enums;

/**
 * The privilege a task's pod runs with. {@code restricted}: a non-root user, no privilege
 * escalation, no capabilities, the runtime's default seccomp profile. {@code elevated}: the image's
 * own user with escalation allowed; where it runs (a sandbox runtime, a plain container, or
 * refused) is the dispatcher's setting, not the task's.
 */
public enum SecurityProfile {
  restricted,
  elevated
}
