package com.guilhermedosantoss.nexus.organizations.application.dto;

/**
 * Entrada de {@code RegisterIdentityUseCase}: o emissor e o subject de um principal autenticado.
 *
 * <p>São strings simples, de propósito: este record é o contrato publicado que outros módulos
 * chamam (a entrada do BFF, {@code IAM-02}, em {@code access}), e eles não podem depender do
 * domínio deste módulo. O caso de uso valida os valores num {@code ExternalIdentity}.
 *
 * <p>A obrigação de quem chama, que nenhum tipo pode impor: os dois valores são lidos de um token
 * cuja assinatura, emissor, audiência e vencimento o Spring Security já validou. Um valor tirado de
 * um cabeçalho, de uma rota, de um parâmetro ou de um corpo não prova nada e nunca pode chegar a
 * este record.
 *
 * <p>O nome é de outra natureza: é mostrado aos colegas e nunca decide nada, então é aceito como
 * veio e limpo pelo caso de uso ({@code GOV-27}). Ainda assim, tem de vir do mesmo token validado,
 * nunca do navegador.
 *
 * @param issuer a claim {@code iss} do token validado, sem alteração
 * @param subject a claim {@code sub} do token validado, sem alteração
 * @param displayName a claim {@code name} do mesmo token, sem alteração; nulo quando ausente
 */
public record RegisterIdentityInput(String issuer, String subject, String displayName) {

  /** Um principal cujo token não trouxe nome. */
  public RegisterIdentityInput(String issuer, String subject) {
    this(issuer, subject, null);
  }

  /** O subject identifica uma pessoa; fica fora dos logs e das mensagens de exceção. */
  @Override
  public String toString() {
    return "RegisterIdentityInput[issuer="
        + issuer
        + ", subject=<redacted>, displayName=<redacted>]";
  }
}
