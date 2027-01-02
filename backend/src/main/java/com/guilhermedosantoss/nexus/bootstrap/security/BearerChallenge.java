package com.guilhermedosantoss.nexus.bootstrap.security;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.AuthenticationException;

/**
 * Os desafios {@code WWW-Authenticate} da API de integração (RFC 6750, seção 3).
 *
 * <p>Os valores são textos fixos de propósito. O desafio que o Spring Security monta por padrão
 * copia a mensagem do decodificador para {@code error_description} ("Signed JWT rejected: Invalid
 * signature", "Jwt expired at ..."), o que conta a um atacante qual conferência falhou, e
 * acrescenta uma URL de {@code resource_metadata} derivada do cabeçalho {@code Host} da requisição,
 * o que reflete a entrada de quem chama e anuncia um documento que esta aplicação não publica. Só o
 * esquema e o código de erro padrão são enviados: é com eles que os clientes OAuth agem (por
 * exemplo, renovar o token diante de {@code invalid_token}).
 *
 * <p>A classificação espelha a que o tratador global de exceções aplica ao corpo ({@code
 * auth.authentication_required} ou {@code auth.invalid_token}); um teste de integração confere que
 * cabeçalho e corpo concordam em todo tipo de recusa.
 */
final class BearerChallenge {

  /** A requisição não trouxe credencial: a RFC 6750 pede só o esquema, sem código de erro. */
  static final String CREDENTIALS_REQUIRED = "Bearer";

  /** A requisição trouxe um token que foi recusado, seja qual for o motivo. */
  static final String INVALID_TOKEN = "Bearer error=\"invalid_token\"";

  /** O token é válido, mas não permite a operação. */
  static final String INSUFFICIENT_SCOPE = "Bearer error=\"insufficient_scope\"";

  private BearerChallenge() {}

  /**
   * Desafio de uma falha de autenticação.
   *
   * @return o valor do cabeçalho, ou {@code null} quando nenhum desafio cabe: a credencial nem pôde
   *     ser conferida (provedor de identidade inalcançável), então a resposta é 503, e pedir ao
   *     cliente que se autentique de novo seria errado
   */
  static String of(AuthenticationException failure) {
    return switch (failure) {
      case AuthenticationServiceException unavailable -> null;
      case InsufficientAuthenticationException anonymous -> CREDENTIALS_REQUIRED;
      case AuthenticationCredentialsNotFoundException anonymous -> CREDENTIALS_REQUIRED;
      default -> INVALID_TOKEN;
    };
  }
}
