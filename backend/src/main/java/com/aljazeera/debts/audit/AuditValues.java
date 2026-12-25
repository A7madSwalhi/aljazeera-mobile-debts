package com.aljazeera.debts.audit;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The fields of something before or after a change. Unlike {@code Map.of} it accepts null. A value
 * is text, a boolean, a whole number, a BigDecimal amount, an enum, a UUID, a date or time, or a
 * collection, map or AuditValues of these.
 */
public final class AuditValues {

  private final Map<String, Object> fields = new LinkedHashMap<>();

  private AuditValues() {}

  /** Nothing before a creation, or nothing after a deletion. */
  public static AuditValues none() {
    return new AuditValues();
  }

  public static AuditValues of(String field, Object value) {
    return none().with(field, value);
  }

  public AuditValues with(String field, Object value) {
    fields.put(field, value);
    return this;
  }

  Map<String, Object> fields() {
    return Collections.unmodifiableMap(fields);
  }
}
