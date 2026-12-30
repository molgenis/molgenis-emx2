package org.molgenis.emx2.sql.cube;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.select;
import static org.jooq.impl.DSL.table;
import static org.jooq.impl.DSL.withRecursive;
import static org.molgenis.emx2.sql.cube.CubeOntologyLevel.ANCESTOR;
import static org.molgenis.emx2.sql.cube.CubeOntologyLevel.FOUND_TERMS;
import static org.molgenis.emx2.sql.cube.CubeOntologyLevel.TERM;
import static org.molgenis.emx2.sql.cube.CubeOntologyLevel.key;
import static org.molgenis.emx2.sql.cube.CubeOntologyLevel.parent;
import static org.molgenis.emx2.sql.cube.CubeOntologyLevel.terms;

import org.jooq.CommonTableExpression;
import org.jooq.Condition;
import org.jooq.Field;
import org.jooq.Name;
import org.jooq.Record2;
import org.jooq.Select;
import org.molgenis.emx2.TableMetadata;

/** Gives each term of an ontology with itself and each of its ancestors. */
record CubeTermAncestors(
    Name alias, TableMetadata ontology, Name parentAlias, Name definitionAlias) {

  static final String DEFINITION = "definition";
  static final String ORDER = "order";

  /** The union drops pairs found before, so a loop of parents ends. */
  CommonTableExpression<?> createCte() {
    CommonTableExpression<?> foundTerms =
        FOUND_TERMS
            .fields(TERM, ANCESTOR)
            .as(createSelfSelect().union(createParentsOfFoundTermsSelect()));
    return alias.as(
        withRecursive(foundTerms)
            .select(field(name(FOUND_TERMS, TERM)), field(name(FOUND_TERMS, ANCESTOR)))
            .from(foundTerms));
  }

  private Select<Record2<Object, Object>> createSelfSelect() {
    return select(key(ontology), key(ontology)).from(terms(ontology));
  }

  private Select<Record2<Object, Object>> createParentsOfFoundTermsSelect() {
    return select(field(name(FOUND_TERMS, TERM)), parent())
        .from(table(FOUND_TERMS))
        .join(terms(ontology))
        .on(key(ontology).eq(field(name(FOUND_TERMS, ANCESTOR))))
        .where(parent().isNotNull());
  }

  Condition sameTerm(Field<Object> term) {
    return field(name(alias, TERM)).eq(term);
  }

  Field<Object> ancestor() {
    return field(name(alias, ANCESTOR));
  }
}
