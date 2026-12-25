package com.aljazeera.debts.common;

import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * A refusal that the user sees. {@link ApiExceptionHandler} turns it into the error format of
 * docs/03-system-design/api.md. Thrown inside a transaction, it rolls it back.
 */
public class ApiException extends RuntimeException {

  private final HttpStatus status;
  private final String code;
  private final Map<String, String> errors;

  /**
   * @param code fixed name for the frontend, such as AMOUNT_EXCEEDS_BALANCE
   * @param detail Arabic text for the user, without secrets
   */
  public ApiException(HttpStatus status, String code, String detail) {
    this(status, code, detail, Map.of());
  }

  /**
   * @param errors Arabic message for each field, by its name in the request
   */
  public ApiException(HttpStatus status, String code, String detail, Map<String, String> errors) {
    super(detail);
    this.status = status;
    this.code = code;
    this.errors = Map.copyOf(errors);
  }

  public HttpStatus getStatus() {
    return status;
  }

  public String getCode() {
    return code;
  }

  public Map<String, String> getErrors() {
    return errors;
  }
}
