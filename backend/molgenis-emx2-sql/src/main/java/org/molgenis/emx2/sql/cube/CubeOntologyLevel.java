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

import javax.annotation.Nullable;
import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record2;
import org.jooq.Record3;
import org.jooq.Select;
import org.jooq.Table;
import org.molgenis.emx2.TableMetadata;

/**
 * The ancestors of the terms of an ontology. With a level, each term has its ancestor at that
 * level, and level 1 holds the top terms. Without a level, each term has itself and each of its
 * parents.
 */
record CubeOntologyLevel(Name ancestorsAlias, TableMetadata ontology, @Nullable Integer level) {

  static final String PARENT = "parent";
  static final String DEFINITION = "definition";
  static final String ORDER = "order";

  private static final Name TERMS = name("terms");
  private static final Name FOUND_TERMS = name("found_terms");
  private static final Name TERM = name("term");
  private static final Name ANCESTOR = name("ancestor");
  private static final Name TERM_LEVEL = name("term_level");

  CommonTableExpression<?> createAncestorsCte() {
    return level == null ? createParentsCte() : createLevelCte();
  }

  /** The union drops pairs found before, so a loop of parents ends. */
  private CommonTableExpression<?> createParentsCte() {
    CommonTableExpression<?> foundTerms =
        FOUND_TERMS
            .fields(TERM, ANCESTOR)
            .as(createSelfSelect().union(createParentsOfFoundTermsSelect()));
    return ancestorsAlias.as(
        withRecursive(foundTerms)
            .select(field(name(FOUND_TERMS, TERM)), field(name(FOUND_TERMS, ANCESTOR)))
            .from(foundTerms));
  }

  private Select<Record2<Object, Object>> createSelfSelect() {
    return select(term(), term()).from(terms());
  }

  private Select<Record2<Object, Object>> createParentsOfFoundTermsSelect() {
    return select(field(name(FOUND_TERMS, TERM)), parent())
        .from(table(FOUND_TERMS))
        .join(terms())
        .on(term().eq(field(name(FOUND_TERMS, ANCESTOR))))
        .where(parent().isNotNull());
  }

  /** Starts at the top terms, so a term in a loop of parents is not in the result. */
  private CommonTableExpression<?> createLevelCte() {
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
    return select(term(), term(), inline(1)).from(terms()).where(parent().isNull());
  }

  private Select<Record3<Object, Object, Integer>> createChildrenOfFoundTermsSelect() {
    Field<Integer> parentLevel = field(name(FOUND_TERMS, TERM_LEVEL), Integer.class);
    Field<Object> ancestorOfParent = field(name(FOUND_TERMS, ANCESTOR));
    return select(
            term(),
            when(parentLevel.lt(inline(level)), term()).otherwise(ancestorOfParent),
            parentLevel.plus(inline(1)))
        .from(terms())
        .join(table(FOUND_TERMS))
        .on(parent().eq(field(name(FOUND_TERMS, TERM))));
  }

  Condition sameTerm(Field<Object> term) {
    return field(name(ancestorsAlias, TERM)).eq(term);
  }

  Field<Object> ancestor() {
    return field(name(ancestorsAlias, ANCESTOR));
  }

  Field<Object> ancestorOf(Field<Object> term) {
    return coalesce(ancestor(), term);
  }

  private Table<?> terms() {
    return tableWithInheritanceJoin(ontology).as(TERMS);
  }

  private Field<Object> term() {
    return field(TERMS.append(ontology.getPrimaryKeyFields().getFirst().getName()));
  }

  private static Field<Object> parent() {
    return field(TERMS.append(PARENT));
  }
}
