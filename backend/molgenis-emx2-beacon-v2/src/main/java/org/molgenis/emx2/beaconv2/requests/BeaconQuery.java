package org.molgenis.emx2.beaconv2.requests;

import static org.molgenis.emx2.beaconv2.common.misc.IncludedResultsetResponses.HIT;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonIgnore;
import io.javalin.http.Context;
import java.util.*;
import java.util.stream.Collectors;
import org.molgenis.emx2.beaconv2.EntryType;
import org.molgenis.emx2.beaconv2.common.misc.Granularity;
import org.molgenis.emx2.beaconv2.common.misc.IncludedResultsetResponses;
import org.molgenis.emx2.beaconv2.endpoints.datasets.Pagination;
import org.molgenis.emx2.beaconv2.filter.Filter;

@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)
public class BeaconQuery {
  private String description;
  private Map<String, BeaconRequestParameters> requestParameters = new HashMap<>();
  private List<Filter> filters = new ArrayList<>();
  private IncludedResultsetResponses includeResultsetResponses = HIT;
  private Pagination pagination = new Pagination();
  private Granularity requestedGranularity = Granularity.RECORD;
  private boolean testMode;
  private EntryType entryType;
  @JsonIgnore private Map<String, String> repeatedUrlParameters = new HashMap<>();

  public String getDescription() {
    return description;
  }

  public List<BeaconRequestParameters> getRequestParameters() {
    return requestParameters.values().stream().toList();
  }

  public void setRequestParameters(Map<String, Object> requestParameters) {
    for (Map.Entry<String, Object> entry : requestParameters.entrySet()) {
      this.requestParameters.put(
          entry.getKey(), new BeaconRequestParameters(entry.getKey(), asText(entry.getValue())));
    }
  }

  private static String asText(Object value) {
    if (value instanceof Collection<?> values) {
      return values.stream().map(String::valueOf).collect(Collectors.joining(","));
    }
    return value == null ? null : String.valueOf(value);
  }

  public List<Filter> getFilters() {
    return filters;
  }

  public IncludedResultsetResponses getIncludeResultsetResponses() {
    return includeResultsetResponses;
  }

  public Pagination getPagination() {
    return pagination;
  }

  public Granularity getRequestedGranularity() {
    return requestedGranularity;
  }

  public boolean isTestMode() {
    return testMode;
  }

  public EntryType getEntryType() {
    return entryType;
  }

  public Map<String, BeaconRequestParameters> getRequestParametersMap() {
    return requestParameters;
  }

  /** The values of a URL parameter that came more than once, joined by commas. */
  public Map<String, String> getRepeatedUrlParameters() {
    return repeatedUrlParameters;
  }

  public EntryType addUrlParameters(Context ctx) {
    Map<String, String> params = ctx.pathParamMap();
    if (params.containsKey("entry_type")) {
      entryType = EntryType.findByName(params.get("entry_type"));
    }
    for (Map.Entry<String, String> urlParam : params.entrySet()) {
      String ref = urlParam.getKey().replaceAll(":", "");
      requestParameters.put(ref, new BeaconRequestParameters(ref, urlParam.getValue()));
    }
    for (Map.Entry<String, List<String>> queryParam : ctx.queryParamMap().entrySet()) {
      if ("limit".equalsIgnoreCase(queryParam.getKey())) {
        pagination.setLimit(Integer.parseInt(queryParam.getValue().get(0)));
      } else if ("skip".equalsIgnoreCase(queryParam.getKey())) {
        pagination.setSkip(Integer.parseInt(queryParam.getValue().get(0)));
      } else if ("requestedGranularity".equalsIgnoreCase(queryParam.getKey())) {
        requestedGranularity = Granularity.fromString(queryParam.getValue().get(0));
      } else if ("filters".equals(queryParam.getKey())) {
        requestParameters.put(
            queryParam.getKey(),
            new BeaconRequestParameters(
                queryParam.getKey(), String.join(",", queryParam.getValue())));
      } else {
        requestParameters.put(
            queryParam.getKey(),
            new BeaconRequestParameters(queryParam.getKey(), queryParam.getValue().get(0)));
        if (queryParam.getValue().size() > 1) {
          repeatedUrlParameters.put(queryParam.getKey(), String.join(",", queryParam.getValue()));
        }
      }
    }

    return this.entryType;
  }
}
