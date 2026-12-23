package org.molgenis.emx2;

/** Selects rows that do not match all of the given filters. */
public class NotFilter extends FilterBean {
  NotFilter(Filter... filters) {
    super((String) null, filters);
  }
}
