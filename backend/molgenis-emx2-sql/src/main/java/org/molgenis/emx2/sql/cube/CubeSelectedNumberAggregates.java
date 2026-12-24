package org.molgenis.emx2.sql.cube;

import java.util.Map;

/** The numbers inside one {@code _sum}, {@code _avg}, {@code _min} or {@code _max}. */
record CubeSelectedNumberAggregates(Map<String, CubeSelectedAggregate> aggregatesByJsonFieldName)
    implements CubeSelected {}
