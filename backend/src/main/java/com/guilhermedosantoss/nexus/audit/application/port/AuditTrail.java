package com.guilhermedosantoss.nexus.audit.application.port;

import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;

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
}
