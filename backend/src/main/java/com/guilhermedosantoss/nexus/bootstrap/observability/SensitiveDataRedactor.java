package com.guilhermedosantoss.nexus.bootstrap.observability;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes credentials and personal data from text that is about to be logged (OBS-01).
 *
 * <p>Why a filter at all, when the application never logs a token on purpose: the dangerous text
 * arrives unplanned, inside the message of an exception thrown by a library (a driver echoing a
 * connection string, an HTTP client quoting a header, a parser quoting the input it refused). This
 * is the last line of defence, applied to every text member of every structured log entry; it does
 * not replace the rule of never logging whole requests or DTOs.
 *
 * <p>What is removed, and why each pattern is shaped as it is:
 *
 * <ul>
 *   <li>a bearer credential ({@code Bearer <token>}): any token in an {@code Authorization} header;
 *   <li>a JSON Web Token anywhere (three base64url segments starting with {@code eyJ}, the encoded
 *       {@code {"}): ID and access tokens quoted without the scheme;
 *   <li>the value of a key that names a secret ({@code password=}, {@code client_secret:}, {@code
 *       token=}, {@code Cookie:} and the like), up to the next separator;
 *   <li>the value of the application's cookies ({@code NEXUS_SESSION}, {@code XSRF-TOKEN});
 *   <li>an invitation token (43 base64url characters, the only shape of that length the
 *       application issues);
 *   <li>a card number: 13 to 19 digits, optionally grouped, that pass the Luhn check, so ordinary
 *       long numbers (timestamps, counters) are left alone;
 *   <li>an e-mail address, masked as {@code j***@domain}: the domain helps an investigation, the
 *       person is not needed (guidelines_observability.md, section 3).
 * </ul>
 *
 * <p>Pure and stateless: safe from any thread, cheap enough for every log entry (the patterns are
 * compiled once, and text without a candidate character is returned without allocation).
 */
public final class SensitiveDataRedactor {

  static final String REDACTED = "[REDACTED]";

  private static final Pattern BEARER =
      Pattern.compile("(?i)\\b(bearer\\s+)[A-Za-z0-9\\-._~+/]+=*");
  private static final Pattern JWT =
      Pattern.compile("\\beyJ[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]{4,}\\.[A-Za-z0-9_-]*");
  private static final Pattern SECRET_KEY_VALUE =
      Pattern.compile(
          "(?i)\\b(password|passwd|pwd|secret|client_secret|token|access_token|refresh_token"
              + "|id_token|api[_-]?key|authorization|cookie|set-cookie)(\\s*[=:]\\s*\"?)"
              + "[^\\s\",;&}]+");
  private static final Pattern APPLICATION_COOKIE =
      Pattern.compile("\\b(NEXUS_SESSION|XSRF-TOKEN|JSESSIONID)=[^;\\s\",]+");
  private static final Pattern INVITATION_TOKEN =
      Pattern.compile("(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{43}(?![A-Za-z0-9_-])");
  private static final Pattern CARD_CANDIDATE =
      Pattern.compile("(?<!\\d)(?:\\d[ -]?){12,18}\\d(?!\\d)");
  private static final Pattern EMAIL =
      Pattern.compile("([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+)");

  private SensitiveDataRedactor() {}

  /**
   * The text with every credential, card number and e-mail replaced or masked.
   *
   * @param text text about to be logged; {@code null} is returned as is
   */
  public static String redact(String text) {
    if (text == null || text.isEmpty()) {
      return text;
    }
    String result = text;
    result = BEARER.matcher(result).replaceAll("$1" + REDACTED);
    result = JWT.matcher(result).replaceAll(REDACTED);
    result = SECRET_KEY_VALUE.matcher(result).replaceAll("$1$2" + REDACTED);
    result = APPLICATION_COOKIE.matcher(result).replaceAll("$1=" + REDACTED);
    result = INVITATION_TOKEN.matcher(result).replaceAll(REDACTED);
    result = redactCardNumbers(result);
    result = EMAIL.matcher(result).replaceAll("$1***@$2");
    return result;
  }

  private static String redactCardNumbers(String text) {
    Matcher candidates = CARD_CANDIDATE.matcher(text);
    StringBuilder out = null;
    int copied = 0;
    while (candidates.find()) {
      String digits = candidates.group().replaceAll("[ -]", "");
      if (passesLuhn(digits)) {
        if (out == null) {
          out = new StringBuilder(text.length());
        }
        out.append(text, copied, candidates.start()).append(REDACTED);
        copied = candidates.end();
      }
    }
    if (out == null) {
      return text;
    }
    return out.append(text, copied, text.length()).toString();
  }

  // The checksum every card number satisfies; most other digit strings do not.
  private static boolean passesLuhn(String digits) {
    int sum = 0;
    boolean doubled = false;
    for (int index = digits.length() - 1; index >= 0; index--) {
      int digit = digits.charAt(index) - '0';
      if (doubled) {
        digit *= 2;
        if (digit > 9) {
          digit -= 9;
        }
      }
      sum += digit;
      doubled = !doubled;
    }
    return sum % 10 == 0;
  }
}
