package org.molgenis.emx2.fuzz;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

class SkeletonProperties {

  @Property
  boolean reversingAStringTwiceGivesTheOriginal(@ForAll String value) {
    String reversed = new StringBuilder(value).reverse().toString();
    return new StringBuilder(c).reverse().toString().equals(value);
  }
}
