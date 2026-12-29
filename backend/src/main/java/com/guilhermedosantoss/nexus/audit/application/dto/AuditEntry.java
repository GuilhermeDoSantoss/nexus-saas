package com.guilhermedosantoss.nexus.audit.application.dto;

import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * One event of the trail as the query shows it (AUD-03). Nothing here is free text: the action, the
 * resource type and the resource identifier are the closed shapes the trail stores, and the roles
 * of a role change are two closed values.
 *
 * @param actorKind which kind of author did it (ORG-04: a platform operator is not an identity;
 *     PAY-04: the platform itself has no person behind it)
 * @param actor the author's identity; present exactly when {@code actorKind} is {@code IDENTITY} (a
 *     platform operator's identifier stays out of the organization's view)
 * @param actorCurrentName the author's display name <b>now</b>, if the author is still an active
 *     member with a name; empty otherwise (decision D5: a fallback, not an error). The trail keeps
 *     no name of its own, so no historical name exists to show
 * @param previousRole the role before a role change; empty for every other event
 * @param newRole the role after a role change; empty for every other event
 */
public record AuditEntry(
    UUID id,
    Instant occurredAt,
    String action,
    String resourceType,
    String resourceId,
    AuditActorKind actorKind,
    Optional<IdentityId> actor,
    Optional<String> actorCurrentName,
    Optional<TenantRole> previousRole,
    Optional<TenantRole> newRole) {

  public AuditEntry {
    Objects.requireNonNull(id, "id");
    Objects.requireNonNull(occurredAt, "occurredAt");
    Objects.requireNonNull(action, "action");
    Objects.requireNonNull(resourceType, "resourceType");
    Objects.requireNonNull(resourceId, "resourceId");
    Objects.requireNonNull(actorKind, "actorKind");
    Objects.requireNonNull(actor, "actor");
    if (actor.isPresent() != (actorKind == AuditActorKind.IDENTITY)) {
      throw new IllegalArgumentException("an identity author, and only one, has an identity");
    }
    Objects.requireNonNull(actorCurrentName, "actorCurrentName");
    Objects.requireNonNull(previousRole, "previousRole");
    Objects.requireNonNull(newRole, "newRole");
  }

  /** The same event with the author's current name, once the batch of names is known. */
  public AuditEntry withActorCurrentName(Optional<String> name) {
    return new AuditEntry(
        id,
        occurredAt,
        action,
        resourceType,
        resourceId,
        actorKind,
        actor,
        name,
        previousRole,
        newRole);
  }
}
