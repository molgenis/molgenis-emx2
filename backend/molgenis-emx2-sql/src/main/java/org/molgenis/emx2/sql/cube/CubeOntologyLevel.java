package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.when;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;

import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Table;
import org.molgenis.emx2.TableMetadata;

/** Replaces the terms of an ontology by their ancestor at a level. Level 1 holds the top terms. */
record CubeOntologyLevel(Name ancestorsAlias, TableMetadata ontology, int level) {

  static final String PARENT = "parent";

  private static final Name TERMS = name("terms");
  private static final Name TERM = name("term");
  private static final Name ANCESTOR = name("ancestor");
  private static final Name TERM_LEVEL = name("term_level");

  /** Starts at the top terms, so a term in a loop of parents is not in the result. */
  CommonTableExpression<?> ancestorsCte() {
    Table<?> terms = tableWithInheritanceJoin(ontology).as(TERMS);
    Field<Object> term = field(TERMS.append(ontology.getPrimaryKeyFields().getFirst().getName()));
    Field<Object> parent = field(TERMS.append(PARENT));
    Field<Integer> parentLevel = field(ancestorsAlias.append(TERM_LEVEL), Integer.class);
    return ancestorsAlias
        .fields(TERM, ANCESTOR, TERM_LEVEL)
        .as(
            select(term, term, inline(1))
                .from(terms)
                .where(parent.isNull())
                .unionAll(
                    select(
                            term,
                            when(parentLevel.lt(inline(level)), term).otherwise(ancestor()),
                            parentLevel.plus(inline(1)))
                        .from(terms)
                        .join(table(ancestorsAlias))
                        .on(sameTerm(parent))));
  }

  Condition sameTerm(Field<Object> term) {
    return field(ancestorsAlias.append(TERM)).eq(term);
  }

  Field<Object> ancestorOf(Field<Object> term) {
    return coalesce(ancestor(), term);
  }

  private Field<Object> ancestor() {
    return field(ancestorsAlias.append(ANCESTOR));
  }
}
