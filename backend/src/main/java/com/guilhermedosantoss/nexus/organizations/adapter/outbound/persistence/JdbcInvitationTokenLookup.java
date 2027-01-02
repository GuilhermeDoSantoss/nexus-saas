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
 * O {@link InvitationTokenLookup} sobre a função restrita {@code lookup.invitation_by_token_hash}
 * (ADR-013), com a role de runtime, antes de existir um contexto de tenant ({@code ACC-04}).
 *
 * <p>O hash entra como parâmetro e nunca volta: a função só devolve os identificadores da
 * organização e do convite. A role de runtime não tem privilégio em {@code token_hash}. Mais de uma
 * linha significaria que a constraint de unicidade sumiu: é um erro, nunca uma escolha. Nada é
 * registrado em log.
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
