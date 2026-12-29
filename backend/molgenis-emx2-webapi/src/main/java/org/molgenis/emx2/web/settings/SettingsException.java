package org.molgenis.emx2.web.settings;

import java.util.List;
import java.util.stream.Collectors;
import org.molgenis.emx2.MolgenisException;

public class SettingsException extends MolgenisException {

  private final transient List<SettingsError> errors;

  public SettingsException(List<SettingsError> errors) {
    super(
        errors.stream()
            .map(error -> error.path() + ": " + error.message())
            .collect(Collectors.joining("; ")));
    this.errors = List.copyOf(errors);
  }

  public List<SettingsError> getErrors() {
    return errors;
  }
}
