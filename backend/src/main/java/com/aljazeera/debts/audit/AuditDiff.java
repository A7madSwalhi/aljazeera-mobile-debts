package com.aljazeera.debts.audit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The changed fields only, ready for JSON and without secrets. A side with nothing to store is
 * null.
 *
 * @param changed whether anything changed, even if it was a secret that is not stored
 */
record AuditDiff(boolean changed, Map<String, Object> oldValues, Map<String, Object> newValues) {

  private static final List<String> SECRET_NAMES =
      List.of(
          "pass",
          "pwd",
          "hash",
          "token",
          "secret",
          "session",
          "cookie",
          "credential",
          "csrf",
          "jwt",
          "apikey",
          "privatekey");

  /** A BCrypt hash, wherever it appears in a text. */
  private static final Pattern PASSWORD_HASH = Pattern.compile("\\$2[abxy]?\\$\\d{2}\\$");

  static AuditDiff between(AuditValues before, AuditValues after) {
    Map<String, Object> left = normalizeMap(before.fields());
    Map<String, Object> right = normalizeMap(after.fields());
    Map<String, Object> oldValues = new LinkedHashMap<>();
    Map<String, Object> newValues = new LinkedHashMap<>();
    collect(left, right, oldValues, newValues);
    return new AuditDiff(
        !oldValues.isEmpty(),
        left.isEmpty() ? null : stored(oldValues),
        right.isEmpty() ? null : stored(newValues));
  }

  /** Both sides get every changed field, so a cleared field is stored as null. */
  private static void collect(
      Map<?, ?> left,
      Map<?, ?> right,
      Map<String, Object> oldValues,
      Map<String, Object> newValues) {
    Set<Object> names = new LinkedHashSet<>(left.keySet());
    names.addAll(right.keySet());
    for (Object key : names) {
      String name = (String) key;
      Object before = left.get(name);
      Object after = right.get(name);
      if (Objects.equals(before, after)) {
        continue;
      }
      if (before instanceof Map<?, ?> beforeMap && after instanceof Map<?, ?> afterMap) {
        Map<String, Object> oldNested = new LinkedHashMap<>();
        Map<String, Object> newNested = new LinkedHashMap<>();
        collect(beforeMap, afterMap, oldNested, newNested);
        if (!oldNested.isEmpty()) {
          oldValues.put(name, oldNested);
          newValues.put(name, newNested);
        }
      } else {
        oldValues.put(name, before);
        newValues.put(name, after);
      }
    }
  }

  private static Map<String, Object> normalizeMap(Map<?, ?> map) {
    Map<String, Object> result = new LinkedHashMap<>();
    map.forEach((key, value) ->
        result.put(key instanceof Enum<?> e ? e.name() : key.toString(), normalize(value)));
    return result;
  }

  /** One form for equal values, so 5 and 5.000 are the same amount. */
  private static Object normalize(Object value) {
    return switch (value) {
      case null -> null;
      case String text -> text;
      case Boolean flag -> flag;
      case Long number -> number;
      case Integer number -> number.longValue();
      case Short number -> number.longValue();
      // More than three decimals is a bug in the caller, so it fails instead of rounding
      case BigDecimal amount -> amount.setScale(3, RoundingMode.UNNECESSARY).toPlainString();
      case Enum<?> constant -> constant.name();
      case UUID id -> id.toString();
      case LocalDate date -> date.toString();
      case LocalTime time -> time.toString();
      case Instant instant -> instant.toString();
      case AuditValues values -> normalizeMap(values.fields());
      case Map<?, ?> map -> normalizeMap(map);
      case Collection<?> items -> {
        List<Object> list = new ArrayList<>();
        items.forEach(item -> list.add(normalize(item)));
        yield list;
      }
      // Floating point, and whole entities that may carry a password hash. Never print the value
      default ->
          throw new IllegalArgumentException(
              "Type not allowed in the audit log: " + value.getClass().getName());
    };
  }

  private static Map<String, Object> stored(Map<String, Object> values) {
    Map<String, Object> safe = withoutSecrets(values);
    return safe.isEmpty() ? null : safe;
  }

  private static Map<String, Object> withoutSecrets(Map<?, ?> map) {
    Map<String, Object> result = new LinkedHashMap<>();
    map.forEach((key, value) -> {
      String name = (String) key;
      if (!isSecret(name, value)) {
        result.put(name, cleaned(value));
      }
    });
    return result;
  }

  private static Object cleaned(Object value) {
    return switch (value) {
      case Map<?, ?> map -> withoutSecrets(map);
      case List<?> list ->
          list.stream().filter(item -> !isHash(item)).map(AuditDiff::cleaned).toList();
      case null, default -> value;
    };
  }

  /** A boolean such as mustChangePassword cannot hold a secret. */
  private static boolean isSecret(String name, Object value) {
    String plain = name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    return isHash(name)
        || isHash(value)
        || (!(value instanceof Boolean) && SECRET_NAMES.stream().anyMatch(plain::contains));
  }

  private static boolean isHash(Object value) {
    return value instanceof String text && PASSWORD_HASH.matcher(text).find();
  }
}
