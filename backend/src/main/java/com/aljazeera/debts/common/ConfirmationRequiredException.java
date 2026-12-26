package com.aljazeera.debts.common;

import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Nothing was saved, and the same request goes through once it carries the warning in {@code
 * confirmed}. Several warnings are asked one after the other.
 */
public class ConfirmationRequiredException extends ApiException {

  private final Warning warning;
  private final transient Map<String, Object> data;

  /**
   * @param detail Arabic text that tells the user what to check before going on
   */
  public ConfirmationRequiredException(Warning warning, String detail) {
    this(warning, detail, Map.of());
  }

  /**
   * @param data what the page needs to show the question, as fields of {@code data} in the answer
   */
  public ConfirmationRequiredException(Warning warning, String detail, Map<String, Object> data) {
    super(HttpStatus.CONFLICT, "CONFIRMATION_REQUIRED", detail);
    this.warning = warning;
    this.data = data;
  }

  public Warning getWarning() {
    return warning;
  }

  Map<String, Object> getData() {
    return data;
  }
}
