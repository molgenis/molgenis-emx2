package org.molgenis.emx2.sql.cube;

import org.molgenis.emx2.MolgenisException;

/**
 * A cube refusal that is about a permission level, which the plan explains with the lowest level.
 */
final class LevelRefusal extends MolgenisException {
  LevelRefusal(String message) {
    super(message);
  }
}
