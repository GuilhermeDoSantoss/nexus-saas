package com.guilhermedosantoss.nexus.organizations.adapter.outbound.persistence;

import com.guilhermedosantoss.nexus.organizations.application.port.ActiveMembershipLookup;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * A consulta de memberships de produção numa fonte de dados escolhida pelo teste, para testes de
 * fora deste pacote que precisam controlar o pool (uma conexão só, ou um banco fora do alcance).
 */
public final class MembershipLookups {

  private MembershipLookups() {}

  /**
   * O {@link ActiveMembershipLookup} de produção, que envia o comando dele por {@code dataSource}.
   */
  public static ActiveMembershipLookup on(DataSource dataSource) {
    return new JdbcActiveMembershipLookup(JdbcClient.create(dataSource));
  }
}
