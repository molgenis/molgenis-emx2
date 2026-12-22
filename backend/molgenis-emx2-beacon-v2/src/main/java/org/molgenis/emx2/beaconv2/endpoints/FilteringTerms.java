package org.molgenis.emx2.beaconv2.endpoints;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.molgenis.emx2.Database;
import org.molgenis.emx2.beaconv2.BeaconSpec;
import org.molgenis.emx2.beaconv2.CountsQuestion;
import org.molgenis.emx2.beaconv2.EntryType;
import org.molgenis.emx2.beaconv2.common.misc.Handover;
import org.molgenis.emx2.beaconv2.endpoints.datasets.DatasetsMeta;
import org.molgenis.emx2.beaconv2.endpoints.datasets.ResponseSummary;
import org.molgenis.emx2.beaconv2.endpoints.filteringterms.FilteringTerm;
import org.molgenis.emx2.beaconv2.endpoints.filteringterms.FilteringTermsFetcher;

@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)
public class FilteringTerms {

  private DatasetsMeta meta;
  private ResponseSummary responseSummary;
  private Map<String, FilteringTerm[]> response;
  private Handover beaconHandovers;

  public FilteringTerms(Database database, BeaconSpec spec) {
    database.tx(
        db -> {
          this.meta = new DatasetsMeta("../beaconFilteringTermsResponse.json", "filteringterms");
          FilteringTerm[] terms = new FilteringTermsFetcher(database).getAllFilteringTerms();
          if (spec == BeaconSpec.BEACON_V2) {
            terms = withCohortRoles(terms);
          }
          this.response = Collections.singletonMap("filteringTerms", terms);
          this.responseSummary = new ResponseSummary();
          this.beaconHandovers = new Handover();
        });
  }

  private static FilteringTerm[] withCohortRoles(FilteringTerm[] terms) {
    List<FilteringTerm> all = new ArrayList<>(Arrays.asList(terms));
    for (String role : CountsQuestion.COHORT_ROLES) {
      for (EntryType entryType : List.of(EntryType.INDIVIDUALS, EntryType.BIOSAMPLES)) {
        all.add(
            new FilteringTerm(
                null,
                "custom",
                CountsQuestion.COHORT_ROLE_PREFIX + role,
                role,
                entryType.getName()));
      }
    }
    return all.toArray(new FilteringTerm[0]);
  }

  public DatasetsMeta getMeta() {
    return meta;
  }

  public ResponseSummary getResponseSummary() {
    return responseSummary;
  }

  public Map<String, FilteringTerm[]> getResponse() {
    return response;
  }

  public Handover getBeaconHandovers() {
    return beaconHandovers;
  }
}
