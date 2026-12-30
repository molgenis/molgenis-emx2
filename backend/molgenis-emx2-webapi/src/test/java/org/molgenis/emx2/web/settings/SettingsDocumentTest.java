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

  @Test
  void reportsAllErrorsOfADefinitionWithTheirLine() {
    String yaml =
        """
        columns:
          - name: 1st
          - name: colour
            type: color
          - name: size
            type: enum
          - name: contacts
            type: parts
            refTable: Nowhere
          - name: max rows
            type: int
            defaultValue: many
          - name: maxRows
            size: 3
        """;

    assertEquals(
        List.of(
            "columns[0]@2",
            "columns[1].type@4",
            "columns[2]@5",
            "columns[4].defaultValue@12",
            "columns[5].size@14",
            "columns[5]@13",
            "columns[3].refTable@9"),
        errorsOf(() -> SettingsDocument.changeDefinition(yaml, "")).stream()
            .map(error -> error.path() + "@" + error.line())
            .toList());
  }

  @Test
  void refusesTextThatIsNotOneDocumentWithNames() {
    for (String yaml :
        List.of(
            "- a list",
            "theme: dark\ntheme: light",
            "theme: [",
            "a: &x 1\nb: *x",
            "a: 1\n---\nb: 2")) {
      assertEquals(1, errorsOf(() -> SettingsDocument.fromYaml(definition, yaml)).size(), yaml);
    }
  }

  private static List<SettingsError> errorsOf(Executable executable) {
    return assertThrows(SettingsException.class, executable).getErrors();
  }
}
