package com.guilhermedosantoss.nexus.audit.application.port;

import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import java.util.List;

/**
 * Append-only storage of audit events.
 *
 * <p>Contract: {@link #append} writes inside the tenant transaction that is already active for the
 * event's organization and refuses to run otherwise. It never opens a transaction of its own: an
 * event committed apart from the change it describes could say "provisioned" about something that
 * was rolled back.
 */
public interface AuditTrail {

  void append(AuditEvent event);

  /**
   * Appends the events of one operation with a single statement. They share the organization, the
   * actor, the action and the resource type; only the identifiers and the resources differ.
   *
   * @throws IllegalArgumentException if the list is empty or the events do not share those values
   */
  void appendAll(List<AuditEvent> events);
}
