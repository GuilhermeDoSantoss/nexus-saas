package com.guilhermedosantoss.nexus.shared.application.dto;

import java.util.Objects;

/**
 * Um cliente OAuth autenticado pela concessão Client Credentials, como a API de integração o vê
 * ({@code IAM-05}): o emissor e o subject do token de acesso validado, e nada mais.
 *
 * <p>Não é um {@link AuthenticatedIdentity}, de propósito: um service principal não é uma pessoa e
 * não tem identidade na plataforma, membership nem papel. Manter os tipos separados garante que
 * nenhum código que espera uma pessoa receba uma máquina por engano.
 *
 * @param issuer o {@code iss} validado do token
 * @param subject o {@code sub} validado do token (a conta de serviço do cliente)
 */
public record ServicePrincipal(String issuer, String subject) {

  /**
   * @throws NullPointerException se algum componente for nulo
   * @throws IllegalArgumentException se algum componente estiver em branco
   */
  public ServicePrincipal {
    Objects.requireNonNull(issuer, "issuer");
    Objects.requireNonNull(subject, "subject");
    if (issuer.isBlank() || subject.isBlank()) {
      throw new IllegalArgumentException("A service principal needs an issuer and a subject");
    }
  }
}
