package com.aljazeera.debts.users;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * What an account may contain (docs/03-system-design/security.md). Every check returns the Arabic
 * message of the problem, or empty. The setup page repeats them in frontend/src/account-rules.ts.
 */
public final class AccountRules {

  private static final Pattern USERNAME = Pattern.compile("[a-z0-9._-]{3,30}");
  private static final int MAX_FULL_NAME = 100;
  private static final int MIN_PASSWORD_CHARACTERS = 10;

  /** BCrypt ignores everything after it. An Arabic letter takes two bytes. */
  private static final int MAX_PASSWORD_BYTES = 72;

  private AccountRules() {}

  /** Usernames are stored in lowercase, so Sara and sara are one account. */
  public static String normalizeUsername(String username) {
    return trim(username).toLowerCase(Locale.ROOT);
  }

  public static String normalizeFullName(String fullName) {
    return trim(fullName);
  }

  public static Optional<String> checkUsername(String normalized) {
    return USERNAME.matcher(normalized).matches()
        ? Optional.empty()
        : Optional.of("اسم المستخدم من 3 إلى 30 حرفًا إنجليزيًا أو رقمًا");
  }

  public static Optional<String> checkFullName(String normalized) {
    if (normalized.isEmpty()) {
      return Optional.of("اكتب الاسم");
    }
    return normalized.length() <= MAX_FULL_NAME
        ? Optional.empty()
        : Optional.of("الاسم 100 حرف على الأكثر");
  }

  public static Optional<String> checkPassword(String password) {
    if (password == null
        || password.codePointCount(0, password.length()) < MIN_PASSWORD_CHARACTERS) {
      return Optional.of("كلمة السر 10 أحرف على الأقل");
    }
    return password.getBytes(StandardCharsets.UTF_8).length <= MAX_PASSWORD_BYTES
        ? Optional.empty()
        : Optional.of("كلمة السر طويلة. أقصاها 72 حرفًا إنجليزيًا أو 36 حرفًا عربيًا");
  }

  private static String trim(String text) {
    return text == null ? "" : text.strip();
  }
}
