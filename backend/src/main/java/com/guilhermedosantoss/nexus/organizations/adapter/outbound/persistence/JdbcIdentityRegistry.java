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
 * {@link IdentityRegistry} no PostgreSQL, com a role de runtime ({@code IAM-04}).
 *
 * <p>O que a role de runtime pode fazer com {@code identities}, por decisão de projeto: INSERT nas
 * três colunas que ela informa, e nada mais. Ela não tem SELECT, então nunca pode listar nem
 * procurar identidades; só descobre o identificador de um principal por {@code
 * lookup.identity_of_principal}, a consulta restrita do ADR-013. As duas coisas são declaradas e
 * cobradas no build ({@code GlobalTableDeclaration}, {@code ApprovedLookupAccess}).
 *
 * <p>Dois comandos, nesta ordem:
 *
 * <ol>
 *   <li>{@code INSERT ... ON CONFLICT DO NOTHING} com um UUID v4 novo. Se o principal é novo, a
 *       linha é criada e o comando informa uma linha. Se já existe, nada acontece. Se outra sessão
 *       está inserindo o mesmo principal neste momento, o PostgreSQL faz este comando esperar no
 *       índice único até ela confirmar (e então nada acontece) ou desfazer (e então esta linha é
 *       criada). Não há duplicidade possível nem erro: quem decide é a constraint única, e não uma
 *       consulta feita antes.
 *   <li>A consulta restrita, que devolve o identificador que vale agora: o que acabou de ser
 *       inserido (visível para a mesma transação antes mesmo do commit) ou o que chegou primeiro.
 * </ol>
 *
 * <p>Por que {@code ON CONFLICT DO NOTHING} sem dizer qual conflito: citar o alvo {@code (issuer,
 * subject)} exige SELECT nessas colunas (sem ele, o PostgreSQL 17 responde 42501), e a role de
 * runtime não o tem de propósito. Sem o alvo, o comando também absorve uma colisão de chave
 * primária entre dois UUIDs aleatórios, que a consulta seguinte mostra como inconsistência em vez
 * de esconder.
 *
 * <p>Transações: nenhuma é aberta aqui (só o adaptador de persistência compartilhado as demarca).
 * Fora de uma transação, cada comando se confirma sozinho. Dentro de uma, os dois participam dela,
 * e um registro feito em um trabalho maior é desfeito com ele. A tabela é global, então não há
 * contexto de tenant a exigir nem a conferir, e é por isso que esta classe não chama {@code
 * TenantTransactionGuard}.
 *
 * <p><strong>Perder a resposta aqui não deixa dúvida a resolver (R-19).</strong> O login é o único
 * caminho que grava sem o executor de transações, e a queda da conexão responde {@code 503} mesmo
 * que o registro tenha sido confirmado. É seguro porque os dois comandos podem ser repetidos: o
 * registro encontra a identidade que já existe, e o nome é gravado de novo com o mesmo valor. Um
 * comando novo nesta classe precisa ter a mesma propriedade, ou passar pelo executor.
 *
 * <p>Nível de isolamento: é o READ COMMITTED, padrão do projeto, que deixa a consulta ver uma linha
 * que outra sessão confirmou enquanto o INSERT esperava. Em REPEATABLE READ ou SERIALIZABLE, o
 * PostgreSQL responde a esse conflito com uma falha de serialização (40001): o registro falha
 * fechado e nunca duplica, mas quem chamou teria de repetir.
 *
 * <p>Nada vai para o log: o subject identifica uma pessoa.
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

  // A role de runtime não lê nem altera identidades; esta função, que pertence à role de escrita,
  // muda o nome de exibição de exatamente este emissor e subject, e nada mais (ADR-015).
  private static final String RECORD_DISPLAY_NAME =
      "select identity_profile.record_display_name(:issuer, :subject, :displayName)";

  private final JdbcClient jdbc;

  JdbcIdentityRegistry(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  @Override
  public RegisteredIdentity register(ExternalIdentity externalIdentity) {
    // UUID.randomUUID() é um UUID versão 4 de um gerador criptograficamente forte; a tabela recusa
    // qualquer outra versão.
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

    // Qualquer um dos dois casos abaixo significa que a integridade do repositório está quebrada
    // (uma colisão de chave primária absorvida pelo INSERT, ou uma consulta que deixou de enxergar
    // a tabela); falhar é a única resposta segura.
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
