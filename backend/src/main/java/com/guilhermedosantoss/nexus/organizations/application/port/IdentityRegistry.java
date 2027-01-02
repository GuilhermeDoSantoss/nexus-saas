package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.domain.identity.DisplayName;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import java.util.Optional;

/**
 * Porta de saída: o registro das identidades globais.
 *
 * <p>O contrato que o adaptador tem de cumprir, porque o caso de uso se apoia nele e não acrescenta
 * nada:
 *
 * <ul>
 *   <li><b>Uma identidade por identidade externa.</b> Qualquer número de chamadas, em sequência ou
 *       simultâneas, com o mesmo emissor e subject devolve o mesmo identificador. A unicidade é
 *       imposta pelo banco (uma constraint de unicidade), nunca por conferir antes e inserir
 *       depois: dois primeiros acessos sempre podem passar juntos pela conferência.
 *   <li><b>Exatamente um primeiro acesso.</b> {@code firstAccess} só é verdadeiro na chamada cuja
 *       linha foi criada; uma chamada simultânea que perdeu a corrida recebe falso e o
 *       identificador de quem venceu.
 *   <li><b>Atômico com quem chama.</b> Dentro de uma transação, o registro é confirmado ou desfeito
 *       com ela; um registro desfeito não deixa identidade nenhuma.
 *   <li><b>Nada mais é revelado.</b> O registro responde sobre uma identidade externa por vez; não
 *       oferece lista nem busca.
 * </ul>
 */
public interface IdentityRegistry {

  /**
   * Devolve a identidade de {@code externalIdentity}, criando-a na primeira chamada.
   *
   * @throws IllegalStateException se o registro não criou nem encontrou a identidade, o que
   *     significa que a integridade dele está quebrada; nunca é um resultado normal
   */
  RegisteredIdentity register(ExternalIdentity externalIdentity);

  /**
   * Grava o nome de exibição de uma identidade já registrada, como veio nesta entrada ({@code
   * GOV-27}). Vazio apaga o nome: a entrada mais recente é a fonte, e quem tirou o nome no provedor
   * não pode continuar mostrando o antigo.
   *
   * <p>Muda o nome de exibição e mais nada, e não revela nada: quem chama não fica sabendo se a
   * identidade existe nem se o nome mudou. Entradas simultâneas da mesma pessoa gravam o mesmo
   * valor; a última vence.
   */
  void recordDisplayName(ExternalIdentity externalIdentity, Optional<DisplayName> displayName);
}
