package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The production membership lookup on a data source chosen by a test, for tests outside this
 * package that need to control the pool (one connection, or an unreachable database).
 */
public final class MembershipLookups {

  private MembershipLookups() {}

  /** The production {@link ActiveMembershipLookup}, issuing its statement on {@code dataSource}. */
  public static ActiveMembershipLookup on(DataSource dataSource) {
    return new JdbcActiveMembershipLookup(JdbcClient.create(dataSource));
  }
}
