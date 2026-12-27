package com.aljazeera.debts.common;

import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;

/**
 * Of two users who opened the same form, the second would put the old values back over the change
 * of the first without knowing. So an edit carries the moment of the values that its user saw.
 */
public final class SeenValues {

  private SeenValues() {}

  /** Only a broken client sends none, so it is not the error of a field. */
  public static void require(Instant seen) {
    if (seen == null) {
      throw new ApiException(
          HttpStatus.BAD_REQUEST, "MALFORMED_REQUEST", "صيغة البيانات المرسلة غير صحيحة.");
    }
  }

  /**
   * Only after the lock of the row, or both edits could pass.
   *
   * @param seen from the request
   * @param saved of the row now
   * @param current what the page shows beside the refused values, with the moment to send next
   */
  public static void refuseIfChanged(
      Instant seen, Instant saved, String code, String detail, Object current) {
    if (!saved.equals(seen)) {
      throw new ApiException(
          HttpStatus.CONFLICT, code, detail, Map.of(), Map.of("current", current));
    }
  }
}
