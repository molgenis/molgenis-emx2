package org.molgenis.emx2.sql.cube;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jooq.DSLContext;
import org.jooq.Record;
import org.jooq.Select;
import org.jooq.conf.ParamType;
import org.jooq.exception.DataAccessException;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.QueryBean;
import org.molgenis.emx2.Row;
import org.molgenis.emx2.sql.SqlMolgenisException;
import org.molgenis.emx2.sql.SqlQuery;
import org.molgenis.emx2.sql.SqlSchemaMetadata;
import org.molgenis.emx2.sql.SqlTableMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SqlCubeQuery extends QueryBean {

  private static final Logger logger = LoggerFactory.getLogger(SqlCubeQuery.class);

  private static final String CUBE = "_cube";

  private final SqlTableMetadata table;

  public SqlCubeQuery(SqlTableMetadata table) {
    super(requireNonNull(table).getTableName() + CUBE);
    this.table = table;
  }

  @Override
  public String retrieveJSON() {
    CubeSelection groups = new CubeSelection(table, this);
    List<CubeSelection> selections = new ArrayList<>(List.of(groups));
    groups
        .subtotals()
        .forEach(totalOver -> selections.add(new CubeSelection(table, this, totalOver)));
    List<Function<DSLContext, List<Object>>> cubes = new ArrayList<>();
    for (CubeSelection selection : selections) {
      Select<Record> cube = cubeSelect(selection);
      cubes.add(jooq -> CubeJson.values(selection.base(), fetchGroups(jooq, cube)));
    }
    List<Object> answer = readAll(cubes).stream().flatMap(List::stream).toList();
    return CubeJson.toJson(table.getIdentifier() + CUBE, answer);
  }

  private List<List<Object>> readAll(List<Function<DSLContext, List<Object>>> cubes) {
    // other connections do not see the changes of an open transaction
    boolean isInTransaction = ((SqlSchemaMetadata) table.getSchema()).getDatabase().inTx();
    if (cubes.size() == 1 || isInTransaction) {
      return cubes.stream().map(cube -> cube.apply(table.getJooq())).toList();
    }
    return SnapshotReader.readAll(table.getJooq(), cubes);
  }

  Select<Record> cubeSelect() {
    return cubeSelect(new CubeSelection(table, this));
  }

  private Select<Record> cubeSelect(CubeSelection selection) {
    SqlQuery filters = new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName());
    return new CubeSqlBuilder(selection, filters).cubeSelect(table.getJooq());
  }

  private static List<Record> fetchGroups(DSLContext jooq, Select<Record> cube) {
    long start = System.currentTimeMillis();
    try {
      List<Record> groups = jooq.fetch(cube);
      if (logger.isInfoEnabled()) {
        logger.info(
            "cube in {}ms: {}", System.currentTimeMillis() - start, cube.getSQL(ParamType.INLINED));
      }
      return groups;
    } catch (DataAccessException e) {
      throw new SqlMolgenisException("Cube failed", e);
    }
  }

  @Override
  public List<Row> retrieveRows(Option... options) {
    throw new MolgenisException("A cube returns JSON, not rows");
  }
}
