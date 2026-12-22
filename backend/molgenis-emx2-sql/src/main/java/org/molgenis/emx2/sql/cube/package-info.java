/**
 * Counts the rows of a table per group, also by values of linked tables, in one SQL statement.
 *
 * <p>Example: {@code Patients_cube { _count site { name } samples { type _count } }}
 *
 * <p>Tables:
 *
 * <ul>
 *   <li><b>Base table</b>: the table whose rows the cube counts, {@code Patients}.
 *   <li><b>Linked table</b>: every other table in the query. It is a ref table or a list table.
 *   <li><b>Ref table</b>: a row leads to at most one row, {@code site}. It is joined directly.
 *   <li><b>List table</b>: a row can lead to many rows, {@code samples}, through a refback or an
 *       array of refs. It gets its own CTE, so that its rows do not multiply the base rows. An
 *       array of plain values is not a list table but a dimension.
 *   <li><b>Path</b>: the linked tables between the base table and a field. Dimensions whose paths
 *       share a list table share its CTE.
 * </ul>
 *
 * <p>Fields:
 *
 * <ul>
 *   <li><b>Dimension</b>: a value to group by, {@code type}.
 *   <li><b>Label</b>: text of a linked row, {@code name}. The cube groups by the key of that row
 *       and joins the text to the finished groups.
 *   <li><b>Aggregate</b>: a number per group: {@code _count}, {@code _exists}, {@code _range},
 *       {@code _sum} or {@code _avg}.
 * </ul>
 *
 * <p>Answer:
 *
 * <ul>
 *   <li><b>Category</b>: one value of a dimension, {@code blood}.
 *   <li><b>Group</b>: one combination of categories, and one row of the answer. A row counts once
 *       in every group that it belongs to.
 * </ul>
 */
package org.molgenis.emx2.sql.cube;
