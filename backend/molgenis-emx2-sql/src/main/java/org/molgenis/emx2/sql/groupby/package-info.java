/**
 * Counts the rows of a table per group, also by values of linked tables, in one SQL statement.
 *
 * <p>Example: {@code Patients_groupBy { _count site { name } samples { type _count } }}
 *
 * <p>Tables:
 *
 * <ul>
 *   <li><b>Base table</b>: the table whose rows are counted, {@code Patients}.
 *   <li><b>Linked table</b>: every other table that the answer shows. It is a ref table or a list
 *       table.
 *   <li><b>Path table</b>: a table on a path of a {@code _by}. The query reads it as a linked
 *       table, and the answer does not show it.
 *   <li><b>Ref table</b>: a row leads to at most one row, {@code site}. It is joined directly.
 *   <li><b>List table</b>: a row can lead to many rows, {@code samples}, through a refback or an
 *       array of refs. It gets its own CTE, so that its rows do not multiply the base rows. An
 *       array of plain values is not a list table but a dimension. An array of refs with only
 *       labels is not a list table either: the query unnests it in the rows of its parent.
 *   <li><b>Unnest</b>: turn one row with an array into one row per element of that array.
 *   <li><b>Path</b>: the linked tables between the base table and a field. Dimensions whose paths
 *       share a list table share its CTE.
 * </ul>
 *
 * <p>Fields:
 *
 * <ul>
 *   <li><b>Dimension</b>: a value to group by, {@code type}.
 *   <li><b>Break</b>: a value where a new group starts, as the column setting {@code groupBreaks}
 *       gives it, such as 18 and 65 for an age. A date without that setting has a break every year.
 *   <li><b>Bin</b>: the range between two breaks, such as 18 to 65. A number, date or period with
 *       breaks is a dimension with one group per bin.
 *   <li><b>Path dimension</b>: a {@code _by}, one dimension along one or more paths, such as {@code
 *       samples.dataset} and {@code cohorts.dataset}. The answer does not show the tables on those
 *       paths. A row counts once under each value that any path reaches, or that every path
 *       reaches.
 *   <li><b>Named group</b>: several values of a path dimension as one group, as the query names
 *       them. The other values stay groups of their own, or come together in one last group.
 *   <li><b>Label</b>: text of a linked row, {@code name}. The query groups by the key of that row
 *       and joins the text to the finished groups.
 *   <li><b>Aggregate</b>: a number per group: {@code _count}, {@code _exists}, {@code _range},
 *       {@code _sum}, {@code _avg}, {@code _min} or {@code _max}.
 * </ul>
 *
 * <p>Answer:
 *
 * <ul>
 *   <li><b>Category</b>: one value of a dimension, {@code blood}.
 *   <li><b>Group</b>: one combination of categories, and one row of the answer. A row counts once
 *       in every group that it belongs to.
 * </ul>
 *
 * <p>Statement:
 *
 * <ul>
 *   <li><b>Link set</b>: the rows of a ref table that one category links to, such as the
 *       instruments of one variable. Categories with the same link set have the same counts, so the
 *       query looks these up once.
 *   <li><b>Pairs</b>: the CTE of a path dimension, with each row and each value that belongs to it
 *       once. One path with one value per row needs no pairs: the query joins its tables.
 *   <li><b>Ancestors</b>: a CTE with each term of an ontology and the terms that it counts under.
 *       With a {@code level} that is its ancestor at the level. With {@code includingParents} it is
 *       the term and each of its parents, down to the level if there is one. With {@code parent} it
 *       is the child of that term that the term is, or is below.
 *   <li><b>Partial aggregate</b>: an aggregate of a linked table, worked out in the CTE of a list
 *       table and added up in the groups. It is possible when each row belongs to one base row.
 *   <li><b>Aggregated table</b>: a linked table whose rows can belong to several base rows. Its
 *       aggregates get their own CTE, which counts each row once per group.
 * </ul>
 *
 * <p>Classes, in reading order:
 *
 * <ul>
 *   <li>{@link org.molgenis.emx2.sql.groupby.GroupBy} runs the steps.
 *   <li>{@code GroupBySelection} is what the user asks, checked against the model and the
 *       permissions.
 *   <li>{@code GroupByRunner} waits for a place, and applies the settings and the time limit.
 *   <li>{@code GroupBySqlPlan} decides how to count, and {@code GroupBySqlBuilder} writes the one
 *       statement.
 *   <li>{@code GroupByJson} turns the rows into JSON.
 * </ul>
 */
package org.molgenis.emx2.sql.groupby;
