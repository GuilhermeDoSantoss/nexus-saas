package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.RegisteredIdentity;
import com.guilhermedosantoss.nexus.organizations.application.port.IdentityRegistry;
import com.guilhermedosantoss.nexus.organizations.domain.identity.DisplayName;
import com.guilhermedosantoss.nexus.organizations.domain.identity.ExternalIdentity;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import java.sql.Types;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link IdentityRegistry} on PostgreSQL, as the runtime role ({@code IAM-04}).
 *
 * <p>What the runtime role may do with {@code identities}, by design: INSERT the three columns it
 * supplies, nothing else. It cannot SELECT, so it can never list or search identities; it learns
 * the identifier of one principal only through {@code lookup.identity_of_principal}, the restricted
 * lookup of ADR-013. Both are declared and enforced in the build ({@code GlobalTableDeclaration},
 * {@code ApprovedLookupAccess}).
 *
 * <p>Two statements, in this order:
 *
 * <ol>
 *   <li>{@code INSERT ... ON CONFLICT DO NOTHING} with a fresh UUID v4. If the principal is new,
 *       the row is created and the statement reports one row. If it exists, nothing happens. If
 *       another session is inserting the same principal at this moment, PostgreSQL makes this
 *       statement wait on the unique index until that session commits (then: nothing happens) or
 *       rolls back (then: this row is created). No duplicate is possible and no error is raised:
 *       the unique constraint, not a check made beforehand, is what decides.
 *   <li>The lookup, which returns the identifier now in place: the one just inserted (visible to
 *       the same transaction even before commit) or the one that won.
 * </ol>
 *
 * <p>Why {@code ON CONFLICT DO NOTHING} without a conflict target: naming the target {@code
 * (issuer, subject)} requires SELECT on those columns (PostgreSQL 17 answers 42501 otherwise), and
 * the runtime role deliberately has none. Without a target the statement also absorbs a primary key
 * collision of two random UUIDs, which the lookup then exposes as an inconsistency instead of
 * hiding it.
 *
 * <p>Transactions: none is opened here (only the shared persistence adapter demarcates
 * transactions). Outside a transaction each statement commits on its own, which is safe because the
 * insert is idempotent. Inside one, both join it, so a registration made during a larger unit of
 * work rolls back with it. The table is global, so no tenant context is needed or checked; this is
 * the reason the class does not call {@code TenantTransactionGuard}.
 *
 * <p>Isolation level: READ COMMITTED, the project's default, is what lets the lookup see a row that
 * another session committed while the insert was waiting. Under REPEATABLE READ or SERIALIZABLE
 * PostgreSQL answers that conflict with a serialization failure (40001) instead: the registration
 * fails closed and never duplicates, but the caller would have to retry.
 *
 * <p>Nothing is logged: the subject identifies a person.
 */
@Component
final class JdbcIdentityRegistry implements IdentityRegistry {

  private static final String REGISTER =
      """
      insert into public.identities (id, issuer, subject)
      values (:id, :issuer, :subject)
      on conflict do nothing
      """;

  private static final String RESOLVE = "select lookup.identity_of_principal(:issuer, :subject)";

  // The runtime role can neither read nor update identities; this function, owned by the writer
  // role, changes the display name of exactly this issuer and subject and nothing else (ADR-015).
  private static final String RECORD_DISPLAY_NAME =
      "select identity_profile.record_display_name(:issuer, :subject, :displayName)";

  private final JdbcClient jdbc;

  JdbcIdentityRegistry(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public RegisteredIdentity register(ExternalIdentity externalIdentity) {
    // UUID.randomUUID() is a version 4 UUID from a cryptographically strong generator; the table
    // rejects any other version.
    UUID candidate = UUID.randomUUID();
    int inserted =
        jdbc.sql(REGISTER)
            .param("id", candidate)
            .param("issuer", externalIdentity.issuer())
            .param("subject", externalIdentity.subject())
            .update();

    List<UUID> resolved =
        jdbc.sql(RESOLVE)
            .param("issuer", externalIdentity.issuer())
            .param("subject", externalIdentity.subject())
            .query(UUID.class)
            .list();
    UUID identity = resolved.isEmpty() ? null : resolved.get(0);

    // Either outcome below means the store's integrity is broken (a primary key collision absorbed
    // by the insert, or a lookup that no longer sees the table); failing is the only safe answer.
    if (identity == null) {
      throw new IllegalStateException("Identity was neither created nor found");
    }
    boolean created = inserted == 1;
    if (created && !identity.equals(candidate)) {
      throw new IllegalStateException("Identity created but resolved to another identifier");
    }
    return new RegisteredIdentity(new IdentityId(identity), created);
  }

  @Override
  public void recordDisplayName(
      ExternalIdentity externalIdentity, Optional<DisplayName> displayName) {
    jdbc.sql(RECORD_DISPLAY_NAME)
        .param("issuer", externalIdentity.issuer())
        .param("subject", externalIdentity.subject())
        .param("displayName", displayName.map(DisplayName::value).orElse(null), Types.VARCHAR)
        .query()
        .listOfRows();
  }
}
