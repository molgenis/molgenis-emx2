package org.molgenis.emx2.web.lens;

import javax.annotation.Nullable;

/** One thing that a criterion of a Lens query asks for; a criterion matches any of them */
sealed interface LensMatch permits LensMatch.Term, LensMatch.Years, LensRange, LensPosition {

  /** A stored value; null stands for an empty column */
  record Term(@Nullable String value) implements LensMatch {}

  /** A period in completed years, both ends included; a null end is open */
  record Years(@Nullable Integer min, @Nullable Integer max) implements LensMatch {

    static String period(int years) {
      return "P" + years + "Y";
    }

    /** The bin of a cube, which leaves out its upper end */
    String bin() {
      if (min != null && max != null && min > max) {
        return period(LensRange.MAX_YEARS + 1) + ",";
      }
      boolean isOpen = min == null || (min == 0 && max != null);
      return (isOpen ? "" : period(min)) + "," + (max == null ? "" : period(max + 1));
    }
  }
}
