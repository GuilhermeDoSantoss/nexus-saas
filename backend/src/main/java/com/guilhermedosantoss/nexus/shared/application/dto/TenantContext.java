package com.guilhermedosantoss.nexus.shared.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Objects;
import java.util.Optional;

/**
 * Quem age em qual organização: o par imutável que acompanha a entrada de todo caso de uso restrito
 * a uma organização e nomeia a organização de toda transação desse tipo.
 *
 * <p>Ele viaja como valor explícito. Nada lê a organização da thread, de um atributo da requisição
 * ou de um campo estático, então trabalho assíncrono não herda uma organização por acidente: ela
 * tem de lhe ser entregue.
 *
 * <p><strong>Quem pode criá-lo.</strong> O código de produção só constrói um contexto no módulo
 * {@code access}, normalmente no resolvedor de acesso à organização, depois de conferir a
 * organização da rota contra a membership ativa do principal autenticado e o estado da organização.
 * As exceções são contratos próprios, cada um com a sua razão. Uma regra de arquitetura recusa
 * qualquer outro lugar de construção. Um identificador de organização enviado por um cliente é só
 * um pedido até essa conferência passar.
 *
 * <p><strong>O que ele não prova.</strong> Ter o contexto de uma pessoa quer dizer que a membership
 * foi conferida; não quer dizer que a ação é permitida. Cada caso de uso ainda autoriza a operação
 * específica na matriz de permissões antes de abrir a transação. O papel do membro não faz parte
 * deste record: o resolvedor o devolve ao lado do contexto, em {@link TenantAccess}, para o código
 * de persistência, que só precisa da organização, nunca ver um dado de autorização.
 *
 * <p><strong>Trabalho da própria plataforma.</strong> Um contexto pode não ter identidade: é o de
 * uma rotina que ninguém pediu, obtido por {@link
 * com.guilhermedosantoss.nexus.shared.application.usecase.SystemTenantAccess}. Ele não é um
 * curinga: o código que precisa saber quem age falha com ele.
 *
 * @param tenantId organização cujos dados a operação pode ler e escrever
 * @param identity identidade em nome de quem a operação roda; vazia quando não é de ninguém
 */
public record TenantContext(TenantId tenantId, Optional<IdentityId> identity) {

  /**
   * Recusa um contexto incompleto.
   *
   * @throws NullPointerException se algum componente for nulo
   */
  public TenantContext {
    Objects.requireNonNull(tenantId, "tenantId");
    Objects.requireNonNull(identity, "identity");
  }

  /** O contexto de alguém que age numa organização, que é o normal. */
  public TenantContext(TenantId tenantId, IdentityId identityId) {
    this(tenantId, Optional.of(Objects.requireNonNull(identityId, "identityId")));
  }

  /**
   * Quem está agindo.
   *
   * @throws IllegalStateException se ninguém estiver. Qualquer valor devolvido no lugar registraria
   *     o trabalho como sendo de alguém
   */
  public IdentityId identityId() {
    return identity.orElseThrow(
        () -> new IllegalStateException("This work is of the platform, and not of a person"));
  }
}
