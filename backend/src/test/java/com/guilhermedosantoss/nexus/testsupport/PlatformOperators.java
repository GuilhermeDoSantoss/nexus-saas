package com.guilhermedosantoss.nexus.testsupport;

import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.postgresql.PGConnection;

/**
 * Os operadores da plataforma no ciclo de vida das organizações ({@code ORG-04}, {@code GOV-35}),
 * criados e usados como o roteiro de suspensão manda: o administrador registra um operador com o
 * bloco do próprio roteiro, que cria um login individual em {@code nexus_platform_operator}; o
 * operador então roda os blocos de suspensão conectado com esse login.
 *
 * <p>Cada operador recebe um login novo e uma senha aleatória, então os testes nunca dividem uma
 * identidade. A senha é definida pela chamada de troca de senha do driver, que já a envia como hash
 * e nunca monta SQL com ela: é o equivalente, nos testes, do {@code \password} do roteiro.
 */
public final class PlatformOperators {

  /** Caminho do roteiro, relativo à raiz do repositório. */
  public static final String RUNBOOK_PATH = "docs/operations/runbooks/organization-suspension.md";

  /** O roteiro cujos blocos esta classe roda. */
  public static final OperatorRunbook RUNBOOK = new OperatorRunbook(RUNBOOK_PATH);

  private static final SecureRandom RANDOM = new SecureRandom();

  private PlatformOperators() {}

  /**
   * Um operador registrado.
   *
   * @param id o identificador no cadastro, gravado como o operador de cada mudança
   * @param handle o nome mostrado no histórico
   * @param login o login do próprio operador no PostgreSQL
   * @param password a senha do login, conhecida só pelo teste
   */
  public record Operator(UUID id, String handle, String login, String password) {

    public Operator {
      Objects.requireNonNull(id, "id");
      Objects.requireNonNull(handle, "handle");
      Objects.requireNonNull(login, "login");
      Objects.requireNonNull(password, "password");
    }

    /** Roda um bloco do roteiro conectado como este operador. */
    public List<String> run(String block, Map<String, Object> variables) throws SQLException {
      return RUNBOOK.queryAs(login, password, block, variables);
    }

    /** Suspende {@code tenant} com o bloco de suspensão do roteiro. */
    public List<String> suspend(UUID tenant, String reason, String reference) throws SQLException {
      return run("suspend", Map.of("tenant_id", tenant, "reason", reason, "reference", reference));
    }

    /** Reativa {@code tenant} com o bloco de reativação do roteiro. */
    public List<String> reactivate(UUID tenant, String reason, String reference)
        throws SQLException {
      return run(
          "reactivate", Map.of("tenant_id", tenant, "reason", reason, "reference", reference));
    }
  }

  /**
   * Registra um operador novo com o bloco do administrador do roteiro e dá uma senha ao login dele.
   */
  public static Operator register() throws SQLException {
    return register(RUNBOOK);
  }

  /**
   * O mesmo com o bloco de outro roteiro: cada um põe o login no grupo do assunto dele ({@link
   * PaymentOperators}).
   */
  static Operator register(OperatorRunbook runbook) throws SQLException {
    String suffix = HexFormat.of().formatHex(bytes(4));
    String handle = "op-" + suffix;
    String login = "op_" + suffix;
    String row =
        runbook.query("register-operator", Map.of("handle", handle, "login", login)).getFirst();
    UUID id = UUID.fromString(row.substring(0, row.indexOf(' ')));
    String password = HexFormat.of().formatHex(bytes(24));
    try (Connection administrator = PostgresTestDatabase.shared().connectAsSuperuser()) {
      administrator
          .unwrap(PGConnection.class)
          .alterUserPassword(login, password.toCharArray(), null);
    }
    return new Operator(id, handle, login, password);
  }

  /** Desativa um operador com o bloco do administrador do roteiro. */
  public static void disable(Operator operator) throws SQLException {
    RUNBOOK.run("disable-operator", Map.of("handle", operator.handle()));
  }

  private static byte[] bytes(int length) {
    byte[] bytes = new byte[length];
    RANDOM.nextBytes(bytes);
    return bytes;
  }
}
