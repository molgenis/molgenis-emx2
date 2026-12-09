package org.molgenis.emx2.rdf;

import static java.util.Map.entry;
import static org.eclipse.rdf4j.model.util.Values.literal;
import static org.molgenis.emx2.rdf.IriGenerator.fileIRI;
import static org.molgenis.emx2.rdf.IriGenerator.rowIRI;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.base.CoreDatatype;
import org.eclipse.rdf4j.model.util.Values;
import org.molgenis.emx2.*;

/**
 * Used for functionalities that are {@link ColumnType} specific. This includes:
 *
 * <ul>
 *   <li>Retrieving the appropiate {@link CoreDatatype.XSD}
 *   <li>The method for extracting the {@link Value}'s for that specific {@link ColumnType} usable
 *       for generating the RDF
 * </ul>
 */
public abstract class ColumnTypeRdfMapper {
  // All ColumnType mappings.
  // mapping.keySet() should be equal to ColumnType.values()
  private static final Map<ColumnType, RdfColumnType> mapping =
      Map.ofEntries(
          // SIMPLE
          entry(ColumnType.BOOL, RdfColumnType.BOOLEAN),
          entry(ColumnType.BOOL_ARRAY, RdfColumnType.BOOLEAN),
          entry(ColumnType.UUID, RdfColumnType.UUID),
          entry(ColumnType.UUID_ARRAY, RdfColumnType.UUID),
          entry(ColumnType.FILE, RdfColumnType.FILE),

          // STRING
          entry(ColumnType.STRING, RdfColumnType.STRING),
          entry(ColumnType.STRING_ARRAY, RdfColumnType.STRING),
          entry(ColumnType.TEXT, RdfColumnType.STRING),
          entry(ColumnType.TEXT_ARRAY, RdfColumnType.STRING),
          entry(ColumnType.JSON, RdfColumnType.STRING),
          entry(ColumnType.ENUM, RdfColumnType.STRING),
          entry(ColumnType.ENUM_ARRAY, RdfColumnType.STRING),

          // NUMERIC
          entry(ColumnType.INT, RdfColumnType.INT),
          entry(ColumnType.INT_ARRAY, RdfColumnType.INT),
          entry(ColumnType.LONG, RdfColumnType.LONG),
          entry(ColumnType.LONG_ARRAY, RdfColumnType.LONG),
          entry(ColumnType.DECIMAL, RdfColumnType.DECIMAL),
          entry(ColumnType.DECIMAL_ARRAY, RdfColumnType.DECIMAL),
          entry(ColumnType.DATE, RdfColumnType.DATE),
          entry(ColumnType.DATE_ARRAY, RdfColumnType.DATE),
          entry(ColumnType.DATETIME, RdfColumnType.DATETIME),
          entry(ColumnType.DATETIME_ARRAY, RdfColumnType.DATETIME),
          entry(ColumnType.PERIOD, RdfColumnType.DURATION),
          entry(ColumnType.PERIOD_ARRAY, RdfColumnType.DURATION),

          // RELATIONSHIP
          entry(ColumnType.REF, RdfColumnType.REFERENCE),
          entry(ColumnType.SELECT, RdfColumnType.REFERENCE),
          entry(ColumnType.RADIO, RdfColumnType.REFERENCE),
          entry(ColumnType.MULTISELECT, RdfColumnType.REFERENCE),
          entry(ColumnType.CHECKBOX, RdfColumnType.REFERENCE),
          entry(ColumnType.REF_ARRAY, RdfColumnType.REFERENCE),
          entry(ColumnType.REFBACK, RdfColumnType.REFERENCE),

          // LAYOUT and other constants
          entry(ColumnType.HEADING, RdfColumnType.SKIP), // Should not be in RDF output.
          entry(ColumnType.SECTION, RdfColumnType.SKIP), // Should not be in RDF output.

          // format flavors that extend a baseType
          entry(ColumnType.AUTO_ID, RdfColumnType.STRING),
          entry(ColumnType.ONTOLOGY, RdfColumnType.ONTOLOGY),
          entry(ColumnType.ONTOLOGY_ARRAY, RdfColumnType.ONTOLOGY),
          entry(ColumnType.EMAIL, RdfColumnType.EMAIL),
          entry(ColumnType.EMAIL_ARRAY, RdfColumnType.EMAIL),
          entry(ColumnType.HYPERLINK, RdfColumnType.URI),
          entry(ColumnType.HYPERLINK_ARRAY, RdfColumnType.URI),
          entry(ColumnType.NON_NEGATIVE_INT, RdfColumnType.NON_NEGATIVE_INT),
          entry(ColumnType.NON_NEGATIVE_INT_ARRAY, RdfColumnType.NON_NEGATIVE_INT));

  /** Retrieve all {@link ColumnType}{@code 's} which have a mapping available. */
  static Set<ColumnType> getMapperKeys() {
    return mapping.keySet();
  }

  public static CoreDatatype.XSD getCoreDataType(Column column) {
    return getCoreDataType(column.getColumnType());
  }

  public static CoreDatatype.XSD getCoreDataType(ColumnType columnType) {
    return mapping.get(columnType).getCoreDatatype();
  }

  /**
   * Returns the output for the defined cell:
   *
   * <ul>
   *   <li>If {@link ColumnType} should not be represented in RDF, returns an empty {@link Set}
   *   <li>If field is empty, returns an empty {@link Set}
   *   <li>If field has value(s), returns a filled {@link Set}
   * </ul>
   */
  public static Set<Value> retrieveValues(
      RdfMapData rdfMapData, final Row row, final Column column) {
    return retrieveValues(rdfMapData, row, column, mapping.get(column.getColumnType()));
  }

  /**
   * Same as {@link #retrieveValues(RdfMapData, Row, Column)}, except manually defining which {@link
   * RdfColumnType} should be used. <br>
   * <br>
   * It is suggested to only use this method if really needed (for example if needing an email as a
   * string literal in RDF instead of default behavior which creates a {@code mailto:} IRI).
   * <strong>Using this incorrectly will cause issues!</strong>
   *
   * @see #retrieveValues(RdfMapData, Row, Column)
   */
  public static Set<Value> retrieveValues(
      RdfMapData rdfMapData,
      final Row row,
      final Column column,
      final RdfColumnType rdfColumnType) {
    return rdfColumnType.isEmpty(row, column)
        ? Set.of()
        : rdfColumnType.retrieveValues(rdfMapData, row, column);
  }

  public enum RdfColumnType {
    BOOLEAN(CoreDatatype.XSD.BOOLEAN) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrieval(row.getBooleanArray(column.getName()), Values::literal);
      }
    },
    UUID(CoreDatatype.XSD.ANYURI) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrievalString(
            row.getStringArray(column.getName()), (i) -> Values.iri("urn:uuid:" + i));
      }
    },
    STRING(CoreDatatype.XSD.STRING) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrievalString(row.getStringArrayPreserveDelimiter(column), Values::literal);
      }
    },
    INT(CoreDatatype.XSD.INT) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrieval(row.getIntegerArray(column.getName()), Values::literal);
      }
    },
    NON_NEGATIVE_INT(CoreDatatype.XSD.NON_NEGATIVE_INTEGER) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrievalString(
            row.getStringArray(column.getName()), (i) -> literal(i, getCoreDatatype()));
      }
    },
    LONG(CoreDatatype.XSD.LONG) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrieval(row.getLongArray(column.getName()), Values::literal);
      }
    },
    DECIMAL(CoreDatatype.XSD.DOUBLE) { // ColumnType.Decimal is stored as Double in PostgreSQL!
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrieval(row.getDecimalArray(column.getName()), Values::literal);
      }
    },
    DATE(CoreDatatype.XSD.DATE) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrieval(
            row.getDateArray(column.getName()), i -> literal(i.toString(), getCoreDatatype()));
      }
    },
    DATETIME(CoreDatatype.XSD.DATETIME) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrieval(
            row.getDateTimeArray(column.getName()),
            i -> literal(formatDateTime(rdfMapData, (LocalDateTime) i), getCoreDatatype()));
      }

      private String formatDateTime(RdfMapData rdfMapData, LocalDateTime dateTime) {
        return rdfMapData.getConfig().hasTimezones()
            ? dateTimeZoneFormatter.format(dateTime.atZone(ZoneId.systemDefault()))
            : dateTimeFormatter.format(dateTime);
      }
    },
    DURATION(CoreDatatype.XSD.DURATION) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrieval(row.getPeriodArray(column.getName()), Values::literal);
      }
    },
    /**
     * URI is treated as-is and no escaping/normalization is done. Any normalization should be done
     * before storing the value and not within an API endpoint.
     */
    URI(CoreDatatype.XSD.ANYURI) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrievalString(row.getStringArray(column.getName()), Values::iri);
      }
    },
    /**
     * EMAIL is treated as-is and no escaping/normalization is done. If this fails, then EMAIL is
     * invalid and should be rejected when value was being stored.
     */
    EMAIL(CoreDatatype.XSD.ANYURI) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return basicRetrievalString(
            row.getStringArray(column.getName()), (i) -> Values.iri("mailto:" + i));
      }
    },
    FILE(CoreDatatype.XSD.ANYURI) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return Set.of(fileIRI(rdfMapData.getBaseURL(), row, column));
      }
    },
    REFERENCE(CoreDatatype.XSD.ANYURI) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        Map<String, String> colNameToRefTableColName =
            column.getReferences().stream()
                .collect(
                    Collectors.toMap(Reference::getColumnName, Reference::getReferencedColumnName));

        // Separate refLink (if present) from the rest.
        String[] refLinkMappingItem =
            column.getRefLink() == null
                ? null
                : new String[] {
                  colNameToRefTableColName.remove(column.getRefLink()),
                  row.getString(column.getRefLink())
                };

        // Process items
        final List<SortedMap<String, String>> itemsToMap = new ArrayList<>();
        for (final String colName : colNameToRefTableColName.keySet()) {
          final String[] values =
              column.isArray()
                  ? row.getStringArray(colName)
                  : new String[] {row.getString(colName)};

          if (values == null) {
            continue;
          }

          for (int i = 0; i < values.length; i++) {
            if (itemsToMap.size() == i) {
              itemsToMap.add(new TreeMap<>());
            }
            SortedMap<String, String> keyValuePairs = itemsToMap.get(i);
            keyValuePairs.put(colNameToRefTableColName.get(colName), values[i]);
          }
        }

        // Add refLink to each item
        if (refLinkMappingItem != null) {
          itemsToMap.forEach(item -> item.put(refLinkMappingItem[0], refLinkMappingItem[1]));
        }

        // Generate IRIs
        return itemsToMap.stream()
            .map(
                item ->
                    rowIRI(
                        rdfMapData.getBaseURL(),
                        column.getRefTable().getRootTable(),
                        new PrimaryKey(item)))
            .collect(Collectors.toUnmodifiableSet());
      }

      @Override
      boolean isEmpty(Row row, Column column) {
        // Composite key requires all fields to be filled. Using refLink from a non-required field
        // could cause a part of the composite key to be defined.
        // Therefore, if a composite key is partly defined, assume it is not defined.
        return column.getReferences().stream()
            .anyMatch(i -> row.getString(i.getColumnName()) == null);
      }
    },
    ONTOLOGY(CoreDatatype.XSD.ANYURI) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        String[] names =
            column.isArray()
                ? row.getStringArray(column.getName())
                : new String[] {row.getString(column.getName())};

        Map<String, IRI> mappedNames =
            rdfMapData
                .getOntologyIriMapper()
                .map(column.getRefTable().getSchemaName(), column.getRefTableName(), names);

        return mappedNames.keySet().stream()
            .map(
                i ->
                    mappedNames.get(i) != null
                        ? mappedNames.get(i)
                        : rowIRI(
                            rdfMapData.getBaseURL(),
                            column.getRefTable().getRootTable(),
                            new PrimaryKey(Map.of("name", i))))
            .collect(Collectors.toUnmodifiableSet());
      }
    },
    SKIP(CoreDatatype.XSD.STRING) {
      @Override
      Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column) {
        return Set.of();
      }
    };

    private static final DateTimeFormatter dateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final DateTimeFormatter dateTimeZoneFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

    private final CoreDatatype.XSD coreDatatype;

    public CoreDatatype.XSD getCoreDatatype() {
      return coreDatatype;
    }

    RdfColumnType(CoreDatatype.XSD coreDatatype) {
      this.coreDatatype = coreDatatype;
    }

    /**
     * Generic retrieval function. Can be used for {@link Values#literal(Object)} or any custom
     * function which outputs a {@link Value}.
     */
    private static Set<Value> basicRetrieval(Object[] object, Function<Object, Value> function) {
      return Arrays.stream(object)
          .map(value -> (Value) function.apply(value))
          .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Similar to {@link #basicRetrieval(Object[], Function)}, but with some changes:
     *
     * <ul>
     *   <li>Enforces {@link Values#literal(String)} to be called when using it as {@code function}
     *       parameter
     *   <li>Removes the need for casting in custom functions that require a {@link String} as input
     * </ul>
     */
    private static Set<Value> basicRetrievalString(
        String[] object, Function<String, Value> function) {
      return Arrays.stream(object)
          .map(value -> (Value) function.apply(value))
          .collect(Collectors.toUnmodifiableSet());
    }

    abstract Set<Value> retrieveValues(RdfMapData rdfMapData, Row row, Column column);

    boolean isEmpty(final Row row, final Column column) {
      return row.getString(column.getName()) == null;
    }
  }
}
