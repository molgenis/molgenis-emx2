package org.molgenis.emx2.sql.groupby;

import static org.jooq.impl.DSL.array;
import static org.jooq.impl.DSL.arrayAppend;
import static org.jooq.impl.DSL.coalesce;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.function;
import static org.jooq.impl.DSL.inline;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.noCondition;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.when;
import static org.jooq.impl.DSL.withRecursive;
import static org.jooq.impl.SQLDataType.CLOB;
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
 * The ancestors of the terms of an ontology, where level 1 holds the top terms. A level CTE gives
 * each term its ancestor at the level. A parents CTE gives each term itself and each of its
 * parents, and with a level only those down to that level. With {@code childrenOf} it gives each
 * term below that term the child that it is, or that it is below.
 */
record GroupByOntologyLevel(
    Name ancestorsAlias,
    TableMetadata ontology,
    @Nullable Integer level,
    @Nullable String childrenOf) {

  static final String PARENT = "parent";
  static final String DEFINITION = "definition";
  static final String ORDER = "order";

  private static final Name TERMS = name("terms");
  private static final Name FOUND_TERMS = name("found_terms");
  private static final Name TERM = name("term");
  private static final Name ANCESTOR = name("ancestor");
  private static final Name TERM_LEVEL = name("term_level");
  private static final Name PATHS = name("paths");
  private static final Name PATH = name("path");

  CommonTableExpression<?> createParentsCte() {
    if (childrenOf != null) {
      return createChildrenCte();
    }
    return level == null ? createAllParentsCte() : createParentsDownToLevelCte();
  }

  /** The union drops pairs found before, so a loop of parents ends. */
  private CommonTableExpression<?> createChildrenCte() {
    Select<Record2<Object, Object>> children = createSelfSelect(parent().cast(CLOB).eq(childrenOf));
    Select<Record2<Object, Object>> termsBelowFoundTerms =
        select(term(), field(name(FOUND_TERMS, ANCESTOR)))
            .from(terms())
            .join(table(FOUND_TERMS))
            .on(parent().eq(field(name(FOUND_TERMS, TERM))));
    CommonTableExpression<?> foundTerms =
        FOUND_TERMS.fields(TERM, ANCESTOR).as(children.union(termsBelowFoundTerms));
    return ancestorsAlias.as(
        withRecursive(foundTerms)
            .select(field(name(FOUND_TERMS, TERM)), field(name(FOUND_TERMS, ANCESTOR)))
            .from(foundTerms));
  }

  private CommonTableExpression<?> createAllParentsCte() {
    CommonTableExpression<?> foundTerms = createFoundTerms(noCondition());
    Field<Object> term = field(name(FOUND_TERMS, TERM));
    Field<Object> ancestor = field(name(FOUND_TERMS, ANCESTOR));
    return ancestorsAlias.as(withRecursive(foundTerms).select(term, ancestor).from(foundTerms));
  }

  /**
   * One walk from the top terms is much faster than all parents joined to the level. The walk
   * misses the terms in a loop of parents, which have no level, so these count with all their
   * parents.
   */
  private CommonTableExpression<?> createParentsDownToLevelCte() {
    CommonTableExpression<?> paths =
        PATHS
            .fields(TERM, PATH, TERM_LEVEL)
            .as(createTopPathsSelect().unionAll(createPathsOfChildrenSelect()));
    Condition isInLoop = term().notIn(select(field(name(PATHS, TERM))).from(table(PATHS)));
    CommonTableExpression<?> foundTerms = createFoundTerms(isInLoop);
    return ancestorsAlias.as(
        withRecursive(paths, foundTerms)
            .select(
                field(name(PATHS, TERM)),
                function("unnest", Object.class, field(name(PATHS, PATH))).as(ANCESTOR))
            .from(table(PATHS))
            .unionAll(
                select(field(name(FOUND_TERMS, TERM)), field(name(FOUND_TERMS, ANCESTOR)))
                    .from(foundTerms)));
  }

  private Select<Record3<Object, String[], Integer>> createTopPathsSelect() {
    return select(term(), array(termAsText()), inline(1)).from(terms()).where(parent().isNull());
  }

  private Select<Record3<Object, String[], Integer>> createPathsOfChildrenSelect() {
    Field<Integer> parentLevel = field(name(PATHS, TERM_LEVEL), Integer.class);
    Field<String[]> pathOfParent = field(name(PATHS, PATH), String[].class);
    return select(
            term(),
            when(parentLevel.lt(inline(level)), arrayAppend(pathOfParent, termAsText()))
                .otherwise(pathOfParent),
            parentLevel.plus(inline(1)))
        .from(terms())
        .join(table(PATHS))
        .on(parent().eq(field(name(PATHS, TERM))));
  }

  /** The union drops pairs found before, so a loop of parents ends. */
  private CommonTableExpression<?> createFoundTerms(Condition startTerms) {
    return FOUND_TERMS
        .fields(TERM, ANCESTOR)
        .as(createSelfSelect(startTerms).union(createParentsOfFoundTermsSelect()));
  }

  private Select<Record2<Object, Object>> createSelfSelect(Condition startTerms) {
    return select(term(), term()).from(terms()).where(startTerms);
  }

  private Select<Record2<Object, Object>> createParentsOfFoundTermsSelect() {
    return select(field(name(FOUND_TERMS, TERM)), parent())
        .from(table(FOUND_TERMS))
        .join(terms())
        .on(term().eq(field(name(FOUND_TERMS, ANCESTOR))))
        .where(parent().isNotNull());
  }

  /** Starts at the top terms, so a term in a loop of parents is not in the result. */
  CommonTableExpression<?> createLevelCte() {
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

  private Field<String> termAsText() {
    return term().cast(CLOB);
  }

  private static Field<Object> parent() {
    return field(TERMS.append(PARENT));
  }
}
