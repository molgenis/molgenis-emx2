package org.molgenis.emx2.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.Schema;

public class TaskReference {
  // for the toString method
  private static ObjectMapper mapper =
      new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL);

  private String id;
  private String schemaName;
  private final String contextPath;

  public TaskReference(String id, String contextPath) {
    this.id = id;
    this.contextPath = contextPath;
  }

  public TaskReference(String id, Schema schema, String contextPath) {
    this(id, contextPath);
    this.schemaName = schema.getName();
  }

  public String getId() {
    return id;
  }

  public String getUrl() {
    if (schemaName != null) {
      return contextPath + "/" + schemaName + "/api/tasks/" + id;
    } else {
      return contextPath + "/api/tasks/" + id;
    }
  }

  @Override
  public String toString() {
    try {
      return mapper.writeValueAsString(this);
    } catch (Exception e) {
      throw new MolgenisException("internal error");
    }
  }
}
