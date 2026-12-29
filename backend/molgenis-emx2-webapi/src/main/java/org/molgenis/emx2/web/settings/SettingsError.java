package org.molgenis.emx2.web.settings;

import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record SettingsError(String path, Integer line, String message) {}
