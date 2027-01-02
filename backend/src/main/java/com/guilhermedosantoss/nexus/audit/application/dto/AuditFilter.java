package com.guilhermedosantoss.nexus.audit.application.dto;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * A que a consulta à trilha se restringe (AUD-03, decisão D6): uma ação exata, um tipo de recurso
 * exato, um identificador de recurso exato e um período {@code [from, to)}. Todo filtro é opcional,
 * e eles se combinam com E. Os valores são comparados exatamente, nunca como padrões, então um
 * filtro não pode virar uma varredura de texto livre. As formas são as que a própria trilha aceita
 * ({@code AuditEvent}); a borda HTTP recusa qualquer outra antes de chegar aqui.
 *
 * @param action por exemplo, {@code membership.role_changed}
 * @param resourceType por exemplo, {@code membership}
 * @param resourceId o identificador de um recurso, como foi registrado
 * @param from o primeiro instante incluído
 * @param to o primeiro instante excluído; depois de {@code from} quando os dois estão presentes
 */
public record AuditFilter(
    Optional<String> action,
    Optional<String> resourceType,
    Optional<String> resourceId,
    Optional<Instant> from,
    Optional<Instant> to) {

  public AuditFilter {
    Objects.requireNonNull(action, "action");
    Objects.requireNonNull(resourceType, "resourceType");
    Objects.requireNonNull(resourceId, "resourceId");
    Objects.requireNonNull(from, "from");
    Objects.requireNonNull(to, "to");
    if (from.isPresent() && to.isPresent() && !to.get().isAfter(from.get())) {
      throw new IllegalArgumentException("The end of the period must come after its start");
    }
  }

  /** Nenhum filtro: a trilha inteira da organização. */
  public static AuditFilter none() {
    return new AuditFilter(
        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
  }
}
