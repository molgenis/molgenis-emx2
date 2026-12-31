package org.molgenis.emx2;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

public class TestTableColumnLabels {
  @Test
  void testTableLabel() {
    TableMetadata tm = new TableMetadata("Foo");
    assertEquals(tm.getLabel(), "Foo");
    tm.setLabel("Bar", "en");
    assertEquals(tm.getLabel(), "Bar");
    tm.setLabel("", "en");
    assertEquals(tm.getLabel(), "Foo");
  }

  @Test
  void testTableDescription() {
    assertNull(
        new TableMetadata("Foo").getDescription(),
        "when no description then table.description should return null");
    TableMetadata tm = new TableMetadata("Foo").setDescription("Foo1");
    assertEquals(tm.getDescription(), "Foo1");
    tm = new TableMetadata("Foo").setDescription("Foo2", "en");
    assertEquals(tm.getDescription(), "Foo2");
  }

  @Test
  void testTableColumn() {
    Column cm = new Column("Foo");
    assertEquals(cm.getLabel(), "Foo");
    cm.setLabel("Bar", "en");
    assertEquals(cm.getLabel(), "Bar");
    cm.setLabel("", "en");
    assertEquals(cm.getLabel(), "Foo");
  }

  @Test
  void labellessNameIsServedWithCapitalFirstLetter() {
    assertEquals("Foo bar", new TableMetadata("foo bar").getLabel());
    assertEquals("Int type", new Column("int type").getLabel());
    assertEquals("mg_insertedBy", new Column("mg_insertedBy").getLabel());
    Column cm = new Column("int type").setLabel("int type", "en");
    assertEquals("int type", cm.getLabel());
    assertEquals("int type", new TableMetadata("foo").setLabel("int type", "en").getLabel());
  }

  @Test
  void labelOfNamelessColumnIsNull() {
    assertNull(new Column("foo").setName(null).getLabel());
  }
}
