package com.guilhermedosantoss.nexus.shared.application.usecase;

import com.guilhermedosantoss.nexus.shared.application.dto.AuthenticatedIdentity;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * Roda a aceitação de um convite numa transação de tenant da organização do convite ({@code
 * ACC-04}), para uma pessoa que ainda não é membro dela.
 *
 * <p>O problema que resolve: toda transação de tenant precisa de um {@link TenantContext}, e só o
 * módulo {@code access} cria um, normalmente depois de provar uma membership ativa ({@link
 * TenantAccessResolver}). Quem aceita um convite não tem membership: ela é escrita nessa mesma
 * transação. Como {@link TenantProvisioning}, esta é uma exceção estreita e nomeada.
 *
 * <p>Por que não serve para entrar numa organização qualquer: ela <b>não recebe identificador de
 * organização</b>, só o SHA-256 do token de um convite. A organização é a do único convite que tem
 * esse hash, encontrado por uma consulta restrita; sem o token secreto, não há por onde entrar. O
 * contexto é entregue a {@code work} para uma transação e nunca é devolvido: ele não leva papel, e
 * depois do commit se chega à organização como a qualquer outra, pelo resolvedor de acesso e pela
 * membership recém-criada.
 */
public interface TenantJoining {

  /**
   * Encontra o convite que tem {@code tokenHash} e, se houver um, abre uma transação de tenant
   * ligada à organização dele, com {@code acceptor} como identidade do contexto, e roda {@code
   * work} com esse contexto e o identificador do convite. Confirma se {@code work} retornar e
   * desfaz se ele lançar.
   *
   * @return o resultado de {@code work}, ou vazio quando nenhum convite tem o hash
   */
  <T> Optional<T> inInvitedTenant(
      AuthenticatedIdentity acceptor, byte[] tokenHash, BiFunction<TenantContext, UUID, T> work);
}
