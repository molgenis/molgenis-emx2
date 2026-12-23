package org.molgenis.emx2.web.lens;

import javax.annotation.Nullable;

/** One thing that a criterion of a Lens query asks for; a criterion matches any of them */
sealed interface LensMatch permits LensMatch.Term, LensMatch.Years, LensRange, LensPosition {

  /** A stored value; null stands for an empty column */
  record Term(@Nullable String value) implements LensMatch {}

  /** A period in completed years, both ends included; a null end is open */
  record Years(@Nullable Integer min, @Nullable Integer max) implements LensMatch {}
}
