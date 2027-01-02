package com.guilhermedosantoss.nexus.testsupport;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/**
 * O SQL do roteiro operacional dos vínculos de service principals ({@code IAM-05}), lido do próprio
 * roteiro e executado como o administrador do banco, do modo como o operador o executa. Veja em
 * {@link OperatorRunbook} como os blocos são achados e recebem os parâmetros.
 */
public final class ServicePrincipalLinkRunbook {

  /** Caminho do roteiro, relativo à raiz do repositório. */
  public static final String PATH = "docs/operations/runbooks/service-principal-link.md";

  private static final OperatorRunbook RUNBOOK = new OperatorRunbook(PATH);

  private ServicePrincipalLinkRunbook() {}

  /** O SQL do bloco chamado {@code name}, como está escrito no roteiro. */
  public static String block(String name) {
    return RUNBOOK.block(name);
  }

  /** Roda um bloco que muda dados; devolve quantas linhas ele mudou. */
  public static int run(String name, Map<String, Object> variables) throws SQLException {
    return RUNBOOK.run(name, variables);
  }

  /**
   * Roda um bloco de consulta; devolve cada linha como o texto das colunas, unidas por um espaço.
   */
  public static List<String> query(String name, Map<String, Object> variables) throws SQLException {
    return RUNBOOK.query(name, variables);
  }
}
