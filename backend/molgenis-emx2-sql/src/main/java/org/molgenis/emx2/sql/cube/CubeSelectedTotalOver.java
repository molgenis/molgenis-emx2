package org.molgenis.emx2.sql.cube;

import java.util.List;

/** The dimensions that a subtotal adds together. A cube that gives the groups has none. */
record CubeSelectedTotalOver(List<String> dimensions) implements CubeSelected {}
