package com.guilhermedosantoss.nexus.audit.application.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A posição depois do último evento mostrado (API-02): o instante e o identificador dele. Os
 * empates de instante são desfeitos pelo identificador, então o par é único e estável mesmo quando
 * vários eventos têm o mesmo instante. Serve aos dois sentidos de leitura: a trilha da organização
 * vai do mais novo ao mais antigo, e o histórico de um projeto, do mais antigo ao mais novo.
 */
public record AuditCursor(Instant occurredAt, UUID id) {

  public AuditCursor {
    Objects.requireNonNull(occurredAt, "occurredAt");
    Objects.requireNonNull(id, "id");
  }
}
