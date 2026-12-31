package org.molgenis.emx2;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Several values of a {@code _by} as one group. A null in the values stands for "no value". */
public record SelectGroup(String name, List<String> values) {

  public SelectGroup {
    requireNonNull(name);
    values = Collections.unmodifiableList(new ArrayList<>(values));
  }

  public static SelectGroup group(String name, String... values) {
    return new SelectGroup(name, Arrays.asList(values));
  }
}
