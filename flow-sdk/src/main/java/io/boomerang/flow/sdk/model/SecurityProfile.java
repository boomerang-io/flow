package io.boomerang.flow.sdk.model;

import com.fasterxml.jackson.annotation.JsonCreator;

/**
 * The privilege a task runs with: {@code restricted} (non-root, no escalation) or {@code elevated}
 * (the image's own user, escalation allowed).
 */
public enum SecurityProfile {
  restricted,
  elevated;

  /** Read a profile from the wire; a value this SDK does not know is null. */
  @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
  public static SecurityProfile from(String value) {
    for (SecurityProfile profile : values()) {
      if (profile.name().equals(value)) {
        return profile;
      }
    }
    return null;
  }
}
