package com.guilhermedosantoss.nexus.organizations.application.usecase;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisterIdentityInput;
import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Registra a identidade global de um principal autenticado no primeiro acesso dele e a resolve em
 * todos os seguintes ({@code IAM-04}).
 *
 * <p>O problema que resolve: uma pessoa que trabalha para uma agência e para uma consultoria tem de
 * ser uma identidade com duas memberships, e não duas contas. A chave da identidade é o emissor e o
 * subject do provedor de identidade, nunca o e-mail, então ela sobrevive a uma troca de endereço e
 * nunca se junta com a conta de outro provedor.
 *
 * <p>O que não faz: não concede nada. Uma identidade registrada não tem organização, papel nem
 * permissão; isso vem das memberships ({@code ORG-02}, {@code ACC-02}) e é conferido em toda
 * requisição restrita à organização ({@code ISO-06}). Também não autentica: a entrada tem de vir de
 * um token que o Spring Security já validou (ver {@link RegisterIdentityInput}).
 *
 * <p>É idempotente e seguro sob concorrência: ver {@code IdentityRegistry}. Quem chama é a entrada
 * do BFF de {@code IAM-02}: {@code IdentityRegisteringOidcUserService}, de {@code access}, o chama
 * quando uma sessão do navegador é estabelecida.
 */
public interface RegisterIdentityUseCase
    extends UseCase<RegisterIdentityInput, RegisteredIdentity> {

  /**
   * Devolve a identidade do principal, criando-a no primeiro acesso.
   *
   * @throws UntrustedIdentityIssuerException se o emissor não é um provedor de identidade
   *     configurado; nada é registrado
   * @throws IllegalArgumentException se os valores não podem vir de um provedor que cumpre o
   *     padrão; nada é registrado
   */
  @Override
  RegisteredIdentity execute(RegisterIdentityInput input);
}
