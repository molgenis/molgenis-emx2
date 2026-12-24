package org.molgenis.emx2.sql.cube;

import java.util.Map;

/** One {@code _sum}, {@code _avg}, {@code _min} or {@code _max}, with an aggregate per column. */
record CubeSelectedColumnAggregate(Map<String, CubeSelectedAggregate> aggregatesByJsonFieldName)
    implements CubeSelected {}
