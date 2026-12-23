package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.dto.InvitationLocator;
import com.guilhermedosantoss.nexus.organizations.application.port.InvitationTokenLookup;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * {@link InvitationTokenLookup} on the restricted function {@code lookup.invitation_by_token_hash}
 * (ADR-013), as the runtime role, before any tenant context exists ({@code ACC-04}).
 *
 * <p>The hash goes in as a bound parameter and never comes back: the function returns the
 * organization and the invitation identifier only. The runtime role has no privilege on {@code
 * token_hash}. More than one row would mean the unique constraint is gone: an error, never a
 * choice. Nothing is logged.
 */
@Component
final class JdbcInvitationTokenLookup implements InvitationTokenLookup {

  private static final String FIND =
      "select tenant_id, invitation_id from lookup.invitation_by_token_hash(:hash)";

  private final JdbcClient jdbc;

  JdbcInvitationTokenLookup(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public Optional<InvitationLocator> find(byte[] tokenHash) {
    List<InvitationLocator> rows =
        jdbc.sql(FIND)
            .param("hash", tokenHash)
            .query((row, number) ->
                new InvitationLocator(
                    new TenantId(row.getObject("tenant_id", UUID.class)),
                    row.getObject("invitation_id", UUID.class)))
            .list();
    if (rows.size() > 1) {
      throw new IllegalStateException("More than one invitation for one token hash");
    }
    return rows.stream().findFirst();
  }
}
