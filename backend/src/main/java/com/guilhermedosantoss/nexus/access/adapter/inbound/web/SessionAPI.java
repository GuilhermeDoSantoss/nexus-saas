package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import com.guilhermedosantoss.nexus.access.adapter.inbound.security.AuthenticatedBrowserUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;

/**
 * A sessão atual do navegador ({@code IAM-02}, {@code IAM-04}).
 *
 * <p>É atendida pela cadeia do navegador, que só deixa passar uma sessão autenticada; sem uma, quem
 * chama recebe {@code 401 auth.authentication_required} e começa uma entrada em {@code
 * /oauth2/authorization/keycloak}. A resposta nunca contém um token.
 */
public interface SessionAPI {

  /** A identidade que entrou nesta sessão do navegador. */
  @Tag(name = "Sessão")
  @Operation(
      operationId = "getSession",
      summary = "Sessão atual",
      description =
          "A identidade da sessão do navegador, o nome de exibição registrado no login (`null`"
              + " quando o provedor de identidade não informou) e se é o primeiro acesso. Nunca"
              + " contém token. Sem sessão, o cliente inicia o login em"
              + " `/oauth2/authorization/keycloak`.")
  @ApiResponse(
      responseCode = "200",
      description = "A sessão",
      content =
          @Content(
              schema = @Schema(implementation = SessionResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"identityId": "2b6e9f14-8c3a-4d71-b5e2-9a0c1d2e3f4a",
                           "displayName": "Bruno Lima", "firstAccess": false,
                           "identityProviderLogoutUrl": "https://id.example.com/realms/nexus/protocol/openid-connect/logout"}
                          """)))
  @GetMapping(path = "/app/api/v1/session", produces = MediaType.APPLICATION_JSON_VALUE)
  SessionResponse currentSession(@AuthenticationPrincipal AuthenticatedBrowserUser user);
}
