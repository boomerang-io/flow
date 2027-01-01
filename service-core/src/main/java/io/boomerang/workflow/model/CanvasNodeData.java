package io.boomerang.workflow.model;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import io.boomerang.common.model.ResultSpec;
import io.boomerang.common.model.RunParam;
import io.boomerang.common.model.WorkflowTaskForeach;
import io.boomerang.common.model.WorkflowTaskRetry;

public class CanvasNodeData {
  
  String name;
  List<RunParam> params;
  List<ResultSpec> results;
  String taskRef;
  // A number pins the node; "latest" follows the task's latest version; none pins the current one
  // on save (WorkflowTask.requestVersion).
  Object taskVersion;
  boolean upgradesAvailable;
  WorkflowTaskForeach foreach;
  // Absent or true mounts the run's workspace; false opts the task out. Carried so an editor
  // save keeps an opt-out authored through the API or YAML.
  Boolean workspace;
  // The task's own timeout, in minutes, and its retry setting: carried for the same reason.
  Long timeout;
  WorkflowTaskRetry retry;
  // True raises the task to elevated: carried so an editor save keeps it.
  Boolean elevated;

  @JsonIgnore
  private Map<String, Object> additionalProperties = new HashMap<>();
  
  public String getName() {
    return name;
  }

  public Boolean getWorkspace() {
    return workspace;
  }

  public void setWorkspace(Boolean workspace) {
    this.workspace = workspace;
  }

  public Long getTimeout() {
    return timeout;
  }

  public void setTimeout(Long timeout) {
    this.timeout = timeout;
  }

  public Boolean getElevated() {
    return elevated;
  }

  public void setElevated(Boolean elevated) {
    this.elevated = elevated;
  }

  public WorkflowTaskRetry getRetry() {
    return retry;
  }

  public void setRetry(WorkflowTaskRetry retry) {
    this.retry = retry;
  }

  public void setName(String label) {
    this.name = label;
  }

  public List<RunParam> getParams() {
    return params;
  }

  public void setParams(List<RunParam> params) {
    this.params = params;
  }
  
  public List<ResultSpec> getResults() {
    return results;
  }

  public void setResults(List<ResultSpec> results) {
    this.results = results;
  }

  public String getTaskRef() {
    return taskRef;
  }

  public void setTaskRef(String templateRef) {
    this.taskRef = templateRef;
  }
  
  @Schema(
      oneOf = {Integer.class, String.class},
      description =
          "The pinned task version, or \"latest\" to run the version that is latest when each run starts."
              + " Left out on save, the node is pinned to the current version.")
  public Object getTaskVersion() {
    return taskVersion;
  }

  public void setTaskVersion(Object taskVersion) {
    this.taskVersion = taskVersion;
  }

  public boolean getUpgradesAvailable() {
    return upgradesAvailable;
  }

  public void setUpgradesAvailable(boolean upgradesAvailable) {
    this.upgradesAvailable = upgradesAvailable;
  }

  public WorkflowTaskForeach getForeach() {
    return foreach;
  }

  public void setForeach(WorkflowTaskForeach foreach) {
    this.foreach = foreach;
  }

  @JsonAnyGetter
  public Map<String, Object> getAdditionalProperties() {
    return this.additionalProperties;
  }

  @JsonAnySetter
  public void setAdditionalProperty(String name, Object value) {
    this.additionalProperties.put(name, value);
  }
}
