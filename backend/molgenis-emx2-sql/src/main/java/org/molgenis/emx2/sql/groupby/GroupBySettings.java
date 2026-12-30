package org.molgenis.emx2.sql.groupby;

import static org.molgenis.emx2.Constants.MOLGENIS_GROUP_BY_MAX_CONCURRENT;
import static org.molgenis.emx2.Constants.MOLGENIS_GROUP_BY_MAX_TIMEOUT_SECONDS;
import static org.molgenis.emx2.Constants.MOLGENIS_GROUP_BY_WORK_MEM_MB;

import javax.annotation.Nullable;
import org.molgenis.emx2.ColumnType;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.PermissionEvaluator;
import org.molgenis.emx2.Schema;
import org.molgenis.emx2.utils.EnvironmentProperty;

/** What grouped counts may use on this server: time, memory, groups, and how many run at once. */
public final class GroupBySettings {

  static final int MAX_GROUPS = 250_000;
  private static final int DEFAULT_TIMEOUT_SECONDS = 10;

  private GroupBySettings() {}

  /** Each grouped count uses one database connection. */
  public static int maxConcurrentGroupedCounts() {
    return setting(MOLGENIS_GROUP_BY_MAX_CONCURRENT, 3);
  }

  static int maxTimeoutSeconds() {
    return setting(MOLGENIS_GROUP_BY_MAX_TIMEOUT_SECONDS, 600);
  }

  static int workMemoryInMb() {
    return setting(MOLGENIS_GROUP_BY_WORK_MEM_MB, 64);
  }

  static int checkTimeout(@Nullable Integer seconds, Schema schema) {
    int maximum = maxTimeoutSeconds();
    if (seconds == null) {
      return Math.min(DEFAULT_TIMEOUT_SECONDS, maximum);
    }
    if (seconds < 1 || seconds > maximum) {
      throw new MolgenisException(
          "The timeout of a grouped count must be from 1 to %d seconds, not %d"
              .formatted(maximum, seconds));
    }
    if (seconds > DEFAULT_TIMEOUT_SECONDS && !PermissionEvaluator.canManage(schema)) {
      throw new MolgenisException(
          "A grouped count with a timeout above %d seconds needs the role Manager of schema '%s', or admin"
              .formatted(DEFAULT_TIMEOUT_SECONDS, schema.getName()));
    }
    return seconds;
  }

  static void checkNotTooManyGroups(int groups) {
    if (groups > MAX_GROUPS) {
      throw new MolgenisException(
          "This grouped count has more than %d groups. Use fewer dimensions, a higher level or a filter, or ask for the first groups with a limit"
              .formatted(MAX_GROUPS));
    }
  }

  private static int setting(String name, int defaultValue) {
    Integer value = (Integer) EnvironmentProperty.getParameter(name, defaultValue, ColumnType.INT);
    if (value == null) {
      return defaultValue;
    }
    if (value < 1) {
      throw new MolgenisException(name + " must be 1 or higher, not " + value);
    }
    return value;
  }
}
