package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.utils.TypeUtils.convertToPascalCase;

import java.util.List;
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

/** Counts the rows of one table, its root, per group of values in the root and linked tables. */
public class SqlCubeQuery extends QueryBean {

  private static final Logger logger = LoggerFactory.getLogger(SqlCubeQuery.class);

  private final SqlTableMetadata table;

  public SqlCubeQuery(SqlTableMetadata table) {
    super(table.getTableName() + "_cube");
    this.table = table;
  }

  @Override
  public String retrieveJSON() {
    CubeSelection selection = new CubeSelection(table, this);
    Select<Record> cube = cubeSelect(selection);
    List<Record> groups = fetchGroups(cube);
    return CubeJson.toJson(convertToPascalCase(getSelect().getColumn()), selection.root(), groups);
  }

  private Select<Record> cubeSelect(CubeSelection selection) {
    SqlQuery filters = new SqlQuery((SqlSchemaMetadata) table.getSchema(), table.getTableName());
    return new CubeSqlBuilder(selection, filters).cubeSelect(table.getJooq());
  }

  private static List<Record> fetchGroups(Select<Record> cube) {
    long start = System.currentTimeMillis();
    try {
      List<Record> groups = cube.fetch();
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
