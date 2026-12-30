package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.when;
import static org.jooq.impl.DSL.withRecursive;
import static org.molgenis.emx2.sql.SqlQuery.tableWithInheritanceJoin;

import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record3;
import org.jooq.Select;
import org.jooq.Table;
import org.molgenis.emx2.TableMetadata;

/** Replaces the terms of an ontology by their ancestor at a level. Level 1 holds the top terms. */
record CubeOntologyLevel(Name ancestorsAlias, TableMetadata ontology, int level) {

  static final String PARENT = "parent";

  static final Name FOUND_TERMS = name("found_terms");
  static final Name TERM = name("term");
  static final Name ANCESTOR = name("ancestor");
  private static final Name TERMS = name("terms");
  private static final Name TERM_LEVEL = name("term_level");

  /** Starts at the top terms, so a term in a loop of parents is not in the result. */
  CommonTableExpression<?> createAncestorsCte() {
    CommonTableExpression<?> foundTerms =
        FOUND_TERMS
            .fields(TERM, ANCESTOR, TERM_LEVEL)
            .as(createTopTermsSelect().unionAll(createChildrenOfFoundTermsSelect()));
    return ancestorsAlias.as(
        withRecursive(foundTerms)
            .select(field(name(FOUND_TERMS, TERM)), field(name(FOUND_TERMS, ANCESTOR)))
            .from(foundTerms));
  }

  private Select<Record3<Object, Object, Integer>> createTopTermsSelect() {
    return select(key(ontology), key(ontology), inline(1))
        .from(terms(ontology))
        .where(parent().isNull());
  }

  private Select<Record3<Object, Object, Integer>> createChildrenOfFoundTermsSelect() {
    Field<Integer> parentLevel = field(name(FOUND_TERMS, TERM_LEVEL), Integer.class);
    Field<Object> ancestorOfParent = field(name(FOUND_TERMS, ANCESTOR));
    return select(
            key(ontology),
            when(parentLevel.lt(inline(level)), key(ontology)).otherwise(ancestorOfParent),
            parentLevel.plus(inline(1)))
        .from(terms(ontology))
        .join(table(FOUND_TERMS))
        .on(parent().eq(field(name(FOUND_TERMS, TERM))));
  }

  Condition sameTerm(Field<Object> term) {
    return field(name(ancestorsAlias, TERM)).eq(term);
  }

  Field<Object> ancestorOf(Field<Object> term) {
    return coalesce(field(name(ancestorsAlias, ANCESTOR)), term);
  }

  static Table<?> terms(TableMetadata ontology) {
    return tableWithInheritanceJoin(ontology).as(TERMS);
  }

  static Field<Object> key(TableMetadata ontology) {
    return field(TERMS.append(ontology.getPrimaryKeyFields().getFirst().getName()));
  }

  static Field<Object> parent() {
    return field(TERMS.append(PARENT));
  }
}
