package io.boomerang.common.model;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.boomerang.common.enums.SecurityProfile;
import jakarta.validation.Valid;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import lombok.Data;

@Data
public class TaskSpec {

  private List<String> arguments;
  private List<String> command;
  private List<@Valid AbstractParam> params = new LinkedList<>();
  private List<TaskEnvVar> envs = new LinkedList<>();
  private String image;
  private List<ResultSpec> results = new LinkedList<>();
  private String script;
  private String workingDir;
  // The privilege this task runs with unless a node raises it. Absent means restricted.
  private SecurityProfile securityProfile;
  @JsonIgnore private Map<String, Object> additionalProperties = new HashMap<>();

  @JsonAnyGetter
  public Map<String, Object> getAdditionalProperties() {
    return this.additionalProperties;
  }

  @JsonAnySetter
  public void setAdditionalProperty(String name, Object value) {
    this.additionalProperties.put(name, value);
  }
}
