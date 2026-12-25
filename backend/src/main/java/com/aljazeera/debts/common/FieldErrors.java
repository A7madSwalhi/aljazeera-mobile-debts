package com.aljazeera.debts.common;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/** Collects the error of every field, so the user sees them all at once. */
public final class FieldErrors {

  private final Map<String, String> errors = new LinkedHashMap<>();

  /**
   * @param field its name in the request
   * @param error Arabic message, or empty if the value is valid
   */
  public FieldErrors add(String field, Optional<String> error) {
    error.ifPresent(message -> errors.putIfAbsent(field, message));
    return this;
  }

  public void throwIfAny() {
    if (!errors.isEmpty()) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_CONTENT,
          "VALIDATION_FAILED",
          "راجع الحقول المحددة ثم حاول مرة أخرى.",
          errors);
    }
  }
}
