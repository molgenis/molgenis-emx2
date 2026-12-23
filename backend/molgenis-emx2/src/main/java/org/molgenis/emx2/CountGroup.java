package org.molgenis.emx2;

import static java.util.Objects.requireNonNull;

import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;

/**
 * How {@link Query#countDistinctPer} groups rows.
 *
 * @param path column names from the queried table to the value
 * @param labels stored value to group name; a null key stands for a row without a value
 * @param yearsPerGroup null, or the size of an age group for a period or date column
 */
public record CountGroup(
    List<String> path, Map<String, String> labels, @Nullable Integer yearsPerGroup) {
  public CountGroup {
    requireNonNull(path);
    requireNonNull(labels);
  }
}
