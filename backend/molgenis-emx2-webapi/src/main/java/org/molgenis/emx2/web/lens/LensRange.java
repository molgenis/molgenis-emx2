package org.molgenis.emx2.web.lens;

import com.fasterxml.jackson.databind.JsonNode;
import io.javalin.http.BadRequestResponse;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.annotation.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The stored values between two ends, both included; a null end is open */
record LensRange(@Nullable Object from, @Nullable Object to) implements LensMatch {
  private static final Logger logger = LoggerFactory.getLogger(LensRange.class);
  private static final String MIN = "min";
  private static final String MAX = "max";
  private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
  static final int MAX_YEARS = 1000;

  static LensMatch parse(JsonNode value, LensMapping.Key key) {
    if (!value.isObject() || !value.properties().stream().allMatch(LensRange::isEnd)) {
      throw wrong(key, "must be an object with 'min', 'max' or both");
    }
    JsonNode min = value.path(MIN);
    JsonNode max = value.path(MAX);
    if (!isGiven(min) && !isGiven(max)) {
      throw wrong(key, "needs 'min' or 'max'");
    }
    return switch (key.kind()) {
      case DATE -> new LensRange(date(min, key), date(max, key));
      case PERIOD -> new LensMatch.Years(years(min, key), years(max, key));
      case AGE ->
          birthDates(years(min, key), years(max, key), LocalDate.now(ZoneId.systemDefault()));
      case VALUE, POSITION ->
          throw new BadRequestResponse(
              "Unsupported type 'BETWEEN' for filter key '" + key.name() + "'");
    };
  }

  private static boolean isEnd(Map.Entry<String, JsonNode> entry) {
    return Set.of(MIN, MAX).contains(entry.getKey());
  }

  private static boolean isGiven(JsonNode end) {
    return !end.isMissingNode() && !end.isNull();
  }

  private static LensRange birthDates(
      @Nullable Integer min, @Nullable Integer max, LocalDate today) {
    return new LensRange(
        max == null ? null : bornBefore(max + 1, today),
        min == null ? null : today.minusYears(min));
  }

  /** The first birth date that is too late to have this age today */
  static LocalDate bornBefore(int age, LocalDate today) {
    return today.minusYears(age).plusDays(1);
  }

  @Nullable
  private static Integer years(JsonNode end, LensMapping.Key key) {
    if (!isGiven(end)) {
      return null;
    }
    if (!end.isIntegralNumber()
        || !end.canConvertToInt()
        || end.asInt() < 0
        || end.asInt() > MAX_YEARS) {
      throw wrong(key, "takes whole years from 0 to " + MAX_YEARS);
    }
    return end.asInt();
  }

  @Nullable
  private static LocalDate date(JsonNode end, LensMapping.Key key) {
    if (!isGiven(end)) {
      return null;
    }
    String text = end.asText();
    if (!end.isTextual() || !DATE.matcher(text).matches()) {
      throw wrong(key, "takes dates as YYYY-MM-DD");
    }
    try {
      return LocalDate.parse(text);
    } catch (DateTimeParseException e) {
      logger.debug("Not a date", e);
      throw wrong(key, "takes dates as YYYY-MM-DD, not '" + text + "'");
    }
  }

  private static BadRequestResponse wrong(LensMapping.Key key, String reason) {
    return new BadRequestResponse("The range of filter key '" + key.name() + "' " + reason);
  }
}
