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
 * Fixa a decisão sobre os metadados de recurso protegido ({@code SEC-05}, RFC 9728): a API de
 * integração <em>não</em> publica {@code /.well-known/oauth-protected-resource}, e o desafio bearer
 * dela nunca anuncia {@code resource_metadata}.
 *
 * <p>Por que não publicar: os clientes de integração são cadastrados por um administrador com o
 * emissor e os scopes do catálogo ({@code docs/architecture/INTEGRATION_API.md}), então a
 * descoberta não acrescenta nenhum passo de que um cliente precise, e o Blueprint não a pede. O
 * desafio padrão do framework anunciava uma URL de metadados montada com o cabeçalho {@code Host}
 * da requisição, que apontava para um documento que não existia: entrada de quem chama refletida
 * num cabeçalho de segurança. Publicar depois é uma extensão com decisão própria, e a URL viria da
 * configuração, nunca da requisição.
 *
 * <p>Se uma mudança começar a publicar o documento ou a anunciá-lo, estes testes falham de
 * propósito: a decisão tem de ser revista, e não escorregar.
 */
@IntegrationTest
class ProtectedResourceMetadataIntegrationTest {

  private final HttpProbe http;

  ProtectedResourceMetadataIntegrationTest(@Value("${local.server.port}") int port) {
    this.http = new HttpProbe(port);
  }

  /** Tanto o documento da raiz quanto o do caminho da API caem na negação padrão. */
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
   * Um {@code Host} e um {@code X-Forwarded-Host} hostis não são refletidos: o desafio é o esquema
   * sem mais nada, sem {@code resource_metadata} e sem host. Uma requisição direta é usada porque
   * um cliente HTTP não deixa quem chama definir {@code Host}.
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
