package com.guilhermedosantoss.nexus.bootstrap.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.HttpProbe;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.ProblemDocument;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Value;

/**
 * Fixes the protected-resource metadata decision ({@code SEC-05}, RFC 9728): the integration API
 * does <em>not</em> publish {@code /.well-known/oauth-protected-resource}, and its bearer challenge
 * never announces {@code resource_metadata}.
 *
 * <p>Why not publish: integration clients are registered by an administrator with the issuer and
 * the scopes of the catalog (`docs/architecture/INTEGRATION_API.md`), so discovery adds no step a
 * client needs, and the Blueprint does not ask for it. The framework's default challenge announced
 * a metadata URL built from the request's {@code Host} header, pointing to a document that did not
 * exist: caller input reflected in a security header. Publishing later is an extension with its own
 * decision, and the URL would come from configuration, never from the request.
 *
 * <p>If a change starts publishing the document or announcing it, these tests fail on purpose: the
 * decision has to be revisited, not drift.
 */
@IntegrationTest
class ProtectedResourceMetadataIntegrationTest {

  private final HttpProbe http;

  ProtectedResourceMetadataIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  /** Both the root document and the one for the API's path fall into the default denial. */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/.well-known/oauth-protected-resource",
        "/.well-known/oauth-protected-resource/api/v1"
      })
  void noMetadataDocumentIsPublished(String path) {
    HttpResponse<String> response = http.get(path);

    assertThat(response.statusCode()).isEqualTo(401);
    assertThat(ProblemDocument.of(response).code()).isEqualTo("auth.authentication_required");
    assertThat(response.body()).doesNotContain("authorization_servers", "\"resource\"");
  }

  /**
   * A hostile {@code Host} and {@code X-Forwarded-Host} are not reflected: the challenge is the
   * bare scheme, with no {@code resource_metadata} and no host. A raw request is used because an
   * HTTP client does not let the caller set {@code Host}.
   */
  @Test
  void theChallengeAnnouncesNoMetadataAndReflectsNoHost() {
    String response =
        http.sendRaw(
            "GET /api/v1/organizations/"
                + UUID.randomUUID()
                + "/projects HTTP/1.1\r\n"
                + "Host: evil.example\r\n"
                + "X-Forwarded-Host: evil.example\r\n"
                + "Connection: close\r\n\r\n");

    assertThat(response).startsWith("HTTP/1.1 401");
    assertThat(response).containsIgnoringCase("\r\nWWW-Authenticate: Bearer\r\n");
    assertThat(response).doesNotContain("resource_metadata", "evil.example");
  }
}
