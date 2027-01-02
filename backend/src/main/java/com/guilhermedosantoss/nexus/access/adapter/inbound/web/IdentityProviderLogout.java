package com.guilhermedosantoss.nexus.access.adapter.inbound.web;

import java.net.URI;
import java.util.Objects;
import org.springframework.web.util.UriComponentsBuilder;

/**
 * O endereço de saída do provedor de identidade, oferecido ao navegador depois da saída local
 * ({@code IAM-02}).
 *
 * <p>Sair da aplicação só encerra a sessão local. O provedor mantém a dele (a entrada única), e
 * encerrá-la é uma navegação do navegador até este endereço, que o provedor pode confirmar com a
 * pessoa. A aplicação nunca afirma ter feito isso.
 *
 * <p>O endereço leva {@code client_id} e {@code post_logout_redirect_uri} e, de propósito, nenhum
 * {@code id_token_hint}: um token numa URL acaba no histórico do navegador, em logs de proxies e no
 * cabeçalho {@code Referer}. O provedor confere o endereço de volta na lista registrada do cliente
 * só com o {@code client_id}.
 *
 * @param url o endereço de saída completo, com os parâmetros já codificados
 */
public record IdentityProviderLogout(URI url) {

  public IdentityProviderLogout {
    Objects.requireNonNull(url, "url");
  }

  /**
   * Monta o endereço a partir do endpoint de encerramento de sessão do provedor e das configurações
   * do cliente.
   */
  public static IdentityProviderLogout of(
      URI endSessionUri, String clientId, String postLogoutRedirectUri) {
    URI url =
        UriComponentsBuilder.fromUri(endSessionUri)
            .queryParam("client_id", clientId)
            .queryParam("post_logout_redirect_uri", postLogoutRedirectUri)
            .encode()
            .build()
            .toUri();
    return new IdentityProviderLogout(url);
  }
}
