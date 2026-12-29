package org.molgenis.emx2.web.settings;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

class SettingsDocumentTest {

  private static final String CUSTOM_DEFINITION =
      """
      columns:
        - name: helpdesk email
          type: email
      """;

  private static final String YAML =
      """
      logo dark: https://example.org/logo-dark.svg
      menu:
        - label: Link types
          submenu:
            - label: MOLGENIS docs
              link type: externalLink
      custom:
        helpdesk email: helpdesk@example.org
      """;

  private static final String JSON =
      """
      {"logoDark":"https://example.org/logo-dark.svg",\
      "menu":[{"label":"Link types",\
      "submenu":[{"label":"MOLGENIS docs","linkType":"externalLink"}]}],\
      "custom":{"helpdeskEmail":"helpdesk@example.org"}}""";

  private final Definition definition = Definition.withCustom(ParsedText.yaml(CUSTOM_DEFINITION));

  @Test
  void translatesNamesToIdsAndBackAtEveryDepth() {
    assertEquals(JSON, SettingsDocument.fromYaml(definition, YAML));
    assertEquals(YAML, SettingsDocument.toYaml(definition, JSON));
  }

  @Test
  void reportsAllNestedErrorsWithTheirLine() {
    String yaml =
        """
        theme: pink
        menu:
          - label: Link types
            submenu:
              - link type: nowhere
        custom:
          helpdesk email: nobody
        """;

    List<SettingsError> errors = errorsOf(() -> SettingsDocument.fromYaml(definition, yaml));

    assertEquals(
        List.of(
            "theme@1",
            "menu[0].submenu[0].link type@5",
            "menu[0].submenu[0].label@5",
            "custom.helpdesk email@7"),
        errors.stream().map(error -> error.path() + "@" + error.line()).toList());
  }

  @Test
  void refusesADefinitionChangeThatNoLongerFitsAStoredValue() {
    String asNumber =
        """
        columns:
          - name: helpdesk email
            type: int
        """;

    for (String change : List.of(asNumber, "")) {
      List<SettingsError> errors = errorsOf(() -> SettingsDocument.changeDefinition(change, JSON));
      assertEquals(
          List.of("custom.helpdeskEmail"), errors.stream().map(SettingsError::path).toList());
    }
  }

  private static List<SettingsError> errorsOf(Executable executable) {
    return assertThrows(SettingsException.class, executable).getErrors();
  }
}
