package com.aljazeera.debts.common;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Our own errors as application/problem+json with a code. Other framework errors keep their default
 * answer without a code, and the frontend shows a general message for them.
 */
@RestControllerAdvice
class ApiExceptionHandler {

  @ExceptionHandler
  ResponseEntity<ProblemDetail> handle(ApiException exception) {
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(exception.getStatus(), exception.getMessage());
    problem.setProperty("code", exception.getCode());
    if (!exception.getErrors().isEmpty()) {
      problem.setProperty("errors", exception.getErrors());
    }
    if (exception instanceof ConfirmationRequiredException confirmation) {
      problem.setProperty("warning", confirmation.getWarning());
      if (!confirmation.getData().isEmpty()) {
        problem.setProperty("data", confirmation.getData());
      }
    }
    return ResponseEntity.status(exception.getStatus())
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }

  /** The reason is dropped on purpose: it can quote what the user typed. */
  @ExceptionHandler(HttpMessageNotReadableException.class)
  ResponseEntity<ProblemDetail> handleUnreadableBody() {
    return handle(
        new ApiException(
            HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "صيغة البيانات المرسلة غير صحيحة."));
  }
}
