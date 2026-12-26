package com.aljazeera.debts.reports;

import java.time.LocalDate;
import java.util.regex.Pattern;

/** A name that Windows, a phone and the header of the answer all take. */
final class ReportFileName {

  /** With the day and the extension it stays under 255 bytes, where an Arabic letter is two. */
  private static final int MAX_LENGTH = 80;

  /** Letters with their tashkeel, and digits. Everything else becomes a hyphen. */
  private static final Pattern NOT_ALLOWED = Pattern.compile("[^\\p{L}\\p{M}\\p{Nd}]+");

  private ReportFileName() {}

  /** Such as تفاصيل-محمد-العلي-2026-12-25.pdf */
  static String of(String name, LocalDate day) {
    String safe = NOT_ALLOWED.matcher(name).replaceAll("-");
    int length = Math.min(safe.length(), MAX_LENGTH);
    if (length < safe.length() && Character.isHighSurrogate(safe.charAt(length - 1))) {
      length--;
    }
    return (safe.substring(0, length) + "-" + day + ".pdf").replaceAll("-{2,}", "-");
  }
}
