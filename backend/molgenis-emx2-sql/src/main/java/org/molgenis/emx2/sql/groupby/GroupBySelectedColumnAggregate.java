package org.molgenis.emx2.sql.groupby;

import java.util.Map;

/** One {@code _sum}, {@code _avg}, {@code _min} or {@code _max}, with an aggregate per column. */
record GroupBySelectedColumnAggregate(Map<String, GroupBySelectedAggregate> aggregatesByName)
    implements GroupBySelected {}
