package com.guilhermedosantoss.nexus.bootstrap.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.RepositoryFiles;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Guards the content security policy of the pages, which is what stands between injected markup and
 * script execution in the interface.
 *
 * <p>Two properties. The policy never contains a source that would defeat it (inline script or
 * style, {@code eval}, a wildcard, another origin); and the frontend's development server sends the
 * very same text, so a page that works while it is being written cannot fail, or rely on something
 * the application refuses, once it is served by the application.
 */
class PageContentSecurityPolicyTest {

  /** The file the frontend's development and preview servers take their policy from. */
  private static final String FRONTEND_POLICY_FILE = "frontend/content-security-policy.js";

  private static final Pattern FRONTEND_POLICY =
      Pattern.compile("DOCUMENT_CONTENT_SECURITY_POLICY\\s*=\\s*\"([^\"]*)\"");

  @Test
  void theFrontendDevelopmentServerSendsTheSamePolicyAsTheApplication() {
    Matcher declared = FRONTEND_POLICY.matcher(RepositoryFiles.read(FRONTEND_POLICY_FILE));

    assertThat(declared.find()).as("policy constant found in %s", FRONTEND_POLICY_FILE).isTrue();
    assertThat(declared.group(1)).isEqualTo(PageResponseHeaders.CONTENT_SECURITY_POLICY);
    assertThat(declared.find()).as("a single declaration").isFalse();
  }

  @Test
  void everythingNotListedIsRefused() {
    assertThat(directives()).first().isEqualTo("default-src 'none'");
  }

  /**
   * Every source is this origin, nothing, or (for images only) an embedded image. A new source is a
   * decision with its own review, not an edit that slips through: this list is the approval.
   */
  @Test
  void noDirectiveAllowsInlineCodeEvalAWildcardOrAnotherOrigin() {
    assertThat(directives())
        .containsExactly(
            "default-src 'none'",
            "script-src 'self'",
            "style-src 'self'",
            "img-src 'self' data:",
            "font-src 'self'",
            "connect-src 'self'",
            "frame-ancestors 'none'",
            "base-uri 'none'",
            "form-action 'none'");
    assertThat(PageResponseHeaders.CONTENT_SECURITY_POLICY)
        .doesNotContain("unsafe-inline", "unsafe-eval", "unsafe-hashes", "*", "http:", "https:");
  }

  private static List<String> directives() {
    return Arrays.stream(PageResponseHeaders.CONTENT_SECURITY_POLICY.split(";"))
        .map(String::strip)
        .toList();
  }
}
