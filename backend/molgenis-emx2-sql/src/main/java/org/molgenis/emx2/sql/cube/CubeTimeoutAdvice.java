package org.molgenis.emx2.sql.cube;

import static org.molgenis.emx2.sql.cube.CubeModel.isRefbackByRef;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.molgenis.emx2.MolgenisException;
import org.molgenis.emx2.TableMetadata;
import org.molgenis.emx2.sql.cube.CubeModel.Access;
import org.molgenis.emx2.sql.cube.CubeModel.Key;
import org.molgenis.emx2.sql.cube.CubeModel.KeyKind;
import org.molgenis.emx2.sql.cube.CubeModel.Node;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a cube that ran out of time tells its user: the list steps of the query, the cubeIndexes
 * entries that would serve them, and the ways out.
 */
final class CubeTimeoutAdvice {
  private static final Logger logger = LoggerFactory.getLogger(CubeTimeoutAdvice.class);

  private static final String WAYS_OUT =
      "Add a filter to the cube, or split it per group: run one cube per value of a dimension.";

  private final String tableName;
  private final int timeoutSeconds;
  private final int maxTimeoutSeconds;

  CubeTimeoutAdvice(String tableName, int timeoutSeconds, int maxTimeoutSeconds) {
    this.tableName = tableName;
    this.timeoutSeconds = timeoutSeconds;
    this.maxTimeoutSeconds = maxTimeoutSeconds;
  }

  MolgenisException whilePlanning() {
    return new MolgenisException(
        "Cube on "
            + tableName
            + " did not finish within "
            + timeoutSeconds
            + " seconds while it was planned. "
            + WAYS_OUT
            + longerLimitAdvice());
  }

  /** Names the list steps, the cubeIndexes entries that would serve them, and ways out. */
  MolgenisException afterPlanning(CubeModel model, SqlCubeCells cells) {
    List<String> steps = new ArrayList<>();
    List<String> missing = new ArrayList<>();
    for (Node node : model.nodes) {
      if (node.isList()) {
        steps.add(node.parent.table.getTableName() + "." + node.link.getName());
        suggestIndex(node, missing, model.keys, cells);
      }
    }
    return new MolgenisException(
        "Cube on "
            + tableName
            + " did not finish within "
            + timeoutSeconds
            + " seconds. List steps in the query: "
            + (steps.isEmpty() ? "none" : String.join(", ", steps))
            + "."
            + indexAdvice(missing)
            + " "
            + WAYS_OUT
            + longerLimitAdvice());
  }

  private String indexAdvice(List<String> missing) {
    if (missing.isEmpty()) {
      return " No cubeIndexes entry applies.";
    }
    return " A cubeIndexes entry would serve it: " + String.join("; ", missing) + ".";
  }

  /** A year or an array dimension of the list is no plain column, so no index serves the keys. */
  private boolean hasUnindexableKey(Node node, List<Key> keys) {
    return keys.stream()
        .filter(key -> key.kind != KeyKind.PRESENCE)
        .filter(
            key ->
                key.origin == node
                    || (key.origin.parent == node && key.origin.access == Access.INLINE))
        .anyMatch(key -> key.owner != node || key.column == null);
  }

  private List<String> entryDimensions(Node node, List<Key> keys, SqlCubeCells cells) {
    List<String> dimensions = new ArrayList<>();
    if (cells != null && node == cells.list()) {
      dimensions.add(cells.refName());
    }
    keys.stream()
        .filter(key -> key.owner == node && key.dimension != null)
        .map(key -> key.dimension)
        .filter(name -> !dimensions.contains(name))
        .forEach(dimensions::add);
    return dimensions;
  }

  /** Adds the entry for the node's keys to the missing list, if a schema save accepts it. */
  private void suggestIndex(Node node, List<String> missing, List<Key> keys, SqlCubeCells cells) {
    if (!isRefbackByRef(node)) {
      return;
    }
    String lead = node.refBack().getName();
    List<String> dimensions = entryDimensions(node, keys, cells);
    if (dimensions.isEmpty()
        || hasUnindexableKey(node, keys)
        || !savable(node.table, dimensions, lead)) {
      return;
    }
    boolean exists =
        node.table.getCubeIndexEntries().stream()
            .anyMatch(
                declaredEntry ->
                    declaredEntry.get(declaredEntry.size() - 1).equals(lead)
                        && new HashSet<>(declaredEntry.subList(0, declaredEntry.size() - 1))
                            .equals(new HashSet<>(dimensions)));
    if (!exists) {
      missing.add(
          "table " + node.table.getTableName() + ": " + String.join(",", dimensions) + "," + lead);
    }
  }

  /** The check a schema save runs on a cubeIndexes entry. */
  private boolean savable(TableMetadata table, List<String> dimensions, String lead) {
    List<String> names = new ArrayList<>(dimensions);
    names.add(lead);
    try {
      table.getCubeIndexDatabaseColumns(names);
      return true;
    } catch (MolgenisException e) {
      logger.trace("cubeIndexes entry {} is not accepted by a schema save", names, e);
      return false;
    }
  }

  private String longerLimitAdvice() {
    return " A Manager of the schema or an admin can run the cube with a longer time limit, up to the"
        + " server maximum of "
        + maxTimeoutSeconds
        + " seconds, with the timeout argument.";
  }
}
