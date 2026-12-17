package org.molgenis.emx2.fuzz.generator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.molgenis.emx2.ColumnType.BOOL;
import static org.molgenis.emx2.ColumnType.DATE;
import static org.molgenis.emx2.ColumnType.INT;
import static org.molgenis.emx2.ColumnType.STRING;

import java.util.List;
import java.util.Set;
import net.jqwik.api.Arbitrary;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.Provide;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.fuzz.model.FuzzColumn;
import org.molgenis.emx2.fuzz.model.FuzzTable;

class SchemaGeneratorProperties {

  @Property
  void hasOneToEightColumns(@ForAll("tables") FuzzTable table) {
    int columnCount = table.columns().size();
    assertTrue(columnCount >= 1 && columnCount <= 8, "column count " + columnCount);
  }

  @Property
  void onlyTheFirstColumnIsAKey(@ForAll("tables") FuzzTable table) {
    List<FuzzColumn> columns = table.columns();
    assertTrue(columns.getFirst().key());

    for (FuzzColumn column : columns.subList(1, columns.size())) {
      assertFalse(column.key(), column.name());
    }
  }

  @Property
  void columnNamesAreUnique(@ForAll("tables") FuzzTable table) {
    long uniqueNames = table.columns().stream().map(FuzzColumn::name).distinct().count();
    assertEquals(table.columns().size(), uniqueNames);
  }

  @Property
  void usesOnlyPhaseOneColumnTypes(@ForAll("tables") FuzzTable table) {
    Set<ColumnType> phaseOneTypes = Set.of(STRING, INT, BOOL, DATE);

    for (FuzzColumn column : table.columns()) {
      assertTrue(phaseOneTypes.contains(column.type()), column.type().name());
    }
  }

  @Provide
  Arbitrary<FuzzTable> tables() {
    return SchemaGenerator.tables();
  }
}
