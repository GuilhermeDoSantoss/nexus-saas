package com.guilhermedosantoss.nexus.audit.application.port;

import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import java.util.List;

/**
 * Armazenamento dos eventos de auditoria, que só recebe acréscimos.
 *
 * <p>Contrato: {@link #append} grava dentro da transação de tenant que já está ativa para a
 * organização do evento, e se recusa a rodar fora dela. Nunca abre uma própria: um evento
 * confirmado à parte da mudança que descreve poderia dizer "criada" sobre algo que foi desfeito.
 */
public interface AuditTrail {

  void append(AuditEvent event);

  /**
   * Acrescenta os eventos de uma operação com um comando só. Eles têm em comum a organização, o
   * autor, a ação e o tipo de recurso; só os identificadores e os recursos diferem.
   *
   * @throws IllegalArgumentException se a lista está vazia ou os eventos não têm esses valores em
   *     comum
   */
  void appendAll(List<AuditEvent> events);
}
