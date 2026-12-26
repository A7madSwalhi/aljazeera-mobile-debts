package com.aljazeera.debts.reports;

import com.aljazeera.debts.common.FieldErrors;
import com.aljazeera.debts.common.TypedAmount;
import com.aljazeera.debts.common.TypedText;
import com.aljazeera.debts.customers.CustomerChoice;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Turns the filters of one report into SQL conditions. Each method checks one filter, and keeps its
 * words beside its condition, so that a report always says what it was filtered by. A filter that
 * is not used gives {@code true}.
 */
final class ReportFilters {

  private static final String NONE = "true";
  private static final Pattern COUNT = Pattern.compile("[0-9]{1,9}");
  private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/uuuu");

  private final ReportRequest request;
  private final LocalDate today;
  private final FieldErrors errors = new FieldErrors();
  private final List<String> words = new ArrayList<>();
  private final Map<String, Object> values = new HashMap<>();

  ReportFilters(ReportRequest request, LocalDate today) {
    this.request = request;
    this.today = today;
    values.put("today", today);
  }

  /** Both ends are in the period. */
  String period(String column) {
    LocalDate from =
        switch (request.period()) {
          case ALL -> null;
          case TODAY -> today;
          case MONTH -> today.withDayOfMonth(1);
          case YEAR -> today.withDayOfYear(1);
          case BETWEEN -> request.from();
        };
    LocalDate to = request.period() == ReportPeriod.BETWEEN ? request.to() : today;
    if (request.period() == ReportPeriod.ALL) {
      words.add("كل الفترات");
      return NONE;
    }
    errors.add("from", problemOf(from, "اختر تاريخ البداية"));
    errors.add("to", problemOf(to, "اختر تاريخ النهاية"));
    if (from == null || to == null) {
      return NONE;
    }
    if (from.isAfter(to)) {
      errors.add("from", Optional.of("اختر تاريخ بداية قبل تاريخ النهاية"));
    }
    words.add(
        from.equals(to)
            ? "يوم " + DAY.format(from)
            : "من " + DAY.format(from) + " إلى " + DAY.format(to));
    values.put("from", from);
    values.put("to", to);
    return column + " BETWEEN :from AND :to";
  }

  /** For a report of what is owed now, which has no period. */
  void untilToday() {
    words.add("حتى اليوم");
  }

  /** For a report that is only about one customer. */
  String oneCustomer(String column, Optional<CustomerChoice> customer) {
    if (request.customerId() == null) {
      errors.add("customerId", Optional.of("اختر الزبون"));
    }
    return customer(column, customer);
  }

  /**
   * @param customer the chosen one, or empty if it does not exist
   */
  String customer(String column, Optional<CustomerChoice> customer) {
    if (request.customerId() == null) {
      return NONE;
    }
    if (customer.isEmpty()) {
      errors.add("customerId", Optional.of("هذا الزبون غير موجود. اختر زبونًا آخر."));
      return NONE;
    }
    words.add("الزبون " + customer.get().fullName());
    values.put("customerId", request.customerId());
    return column + " = :customerId";
  }

  /** BR-23: the number itself is not more than it. */
  String count(String column) {
    String typed = TypedText.toNumberText(request.count());
    if (typed.isEmpty()) {
      return NONE;
    }
    if (!COUNT.matcher(typed).matches()) {
      errors.add("count", Optional.of("اكتب عدد الفواتير رقمًا صحيحًا"));
      return NONE;
    }
    int count = Integer.parseInt(typed);
    words.add(count == 1 ? "أكثر من فاتورة واحدة" : "عدد الفواتير أكثر من " + count);
    values.put("count", count);
    return column + " > :count";
  }

  String amount() {
    return amount(request.basis().column, request.basis().words);
  }

  /** BR-23: the amount itself is not more than it. */
  String amount(String column, String name) {
    if (TypedText.clean(request.amount()).isEmpty()) {
      return NONE;
    }
    Optional<BigDecimal> amount = TypedAmount.parse(request.amount());
    if (amount.isEmpty()) {
      errors.add("amount", Optional.of("اكتب المبلغ رقمًا، بثلاث منازل عشرية كحد أقصى"));
      return NONE;
    }
    words.add(name + " أكثر من " + amount.get().toPlainString() + " د.أ");
    values.put("amount", amount.get());
    return column + " > :amount";
  }

  String status() {
    if (request.status() == null) {
      return NONE;
    }
    words.add(request.status().words);
    return request.status().condition;
  }

  String method(String column) {
    if (request.method() == null) {
      return NONE;
    }
    words.add(
        switch (request.method()) {
          case CASH -> "نقدًا";
          case CLIQ -> "كليك";
          case OTHER -> "طريقة دفع أخرى";
        });
    values.put("method", request.method().name());
    return column + " = :method";
  }

  /** For the parameters of the query. Refuses the report when a filter is wrong. */
  Map<String, Object> values() {
    errors.throwIfAny();
    return values;
  }

  /** The filters in use, the time first. */
  List<String> words() {
    return words;
  }

  /** ISO also has years such as +999999999, which PostgreSQL does not. */
  private static Optional<String> problemOf(LocalDate day, String message) {
    return day == null || day.getYear() < 1 || day.getYear() > 9999
        ? Optional.of(message)
        : Optional.empty();
  }
}
