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
 * Current browser session ({@code IAM-02}, {@code IAM-04}).
 *
 * <p>Served by the browser filter chain, which only lets an authenticated session through; without
 * one the caller receives {@code 401 auth.authentication_required} and starts a login at {@code
 * /oauth2/authorization/keycloak}. The response never contains a token.
 */
public interface SessionAPI {

  /** The signed-in identity of this browser session. */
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
