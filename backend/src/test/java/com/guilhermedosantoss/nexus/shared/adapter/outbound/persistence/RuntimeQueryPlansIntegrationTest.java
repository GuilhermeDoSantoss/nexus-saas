package com.guilhermedosantoss.nexus.shared.adapter.outbound.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PaymentFixture;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@code EXPLAIN (ANALYZE, BUFFERS)} das instruções de runtime nas tabelas que existem, executadas
 * como a produção as executa ({@code ISO-05}): com a role de runtime, dentro de uma transação
 * vinculada a uma organização, então a condição do Row-Level Security faz parte de todo plano.
 *
 * <p>Os dados misturam tamanhos de organização: 1.000 organizações, uma com 2.000 membros (50 deles
 * removidos), uma com 3 e 298 com 60: 19.883 memberships. Projetos e tarefas seguem os mesmos
 * tamanhos: 40 projetos (metade arquivados) de 100 tarefas, um de 3 tarefas, e dois de 50 tarefas
 * em cada organização média: 33.803 tarefas. Os pagamentos são mais do que qualquer organização
 * real terá: 500 na grande e 5 em cada uma das outras com membros, 1.995 ao todo, um deles em
 * aberto em cada organização. As estatísticas são coletadas antes do planejamento.
 *
 * <p>As asserções não citam nós do plano nem índices. Cada uma limita as linhas que uma instrução
 * <em>examina</em> na tabela (as produzidas mais as removidas por filtros, em todas as repetições):
 * uma instrução de uma organização nunca pode examinar linhas de outras. É para essa propriedade
 * que existem as chaves que começam pela organização, e ela falha com uma leitura sequencial de uma
 * tabela grande, com uma condição de política que o planejador não consegue usar ou com uma chave
 * que falta, seja qual for o nome do plano. Tabelas minúsculas (o catálogo de planos, de duas
 * linhas) são medidas e registradas no log sem limite: ali a leitura sequencial é o plano certo.
 * Pelo mesmo motivo, uma tabela com limite precisa de linhas suficientes de outras organizações,
 * seja lá o que as outras suítes deixaram no banco compartilhado: enquanto a organização medida
 * tinha um quarto das memberships e todas as participações, ler a tabela inteira era um plano
 * razoável, e dois limites passavam ou falhavam conforme a ordem das suítes. Tempos e buffers vão
 * para o log como registro e nunca são verificados: são números de laboratório de um contêiner de
 * teste, e não de produção.
 */
@IntegrationTest
class RuntimeQueryPlansIntegrationTest {

  private static final Logger LOGGER =
      LoggerFactory.getLogger(RuntimeQueryPlansIntegrationTest.class);
  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final String ISSUER = "https://plan.test.invalid/realms/runtime";

  private static final int ORGANIZATIONS = 1_000;
  private static final int LARGE_MEMBERS = 2_000;
  private static final int LARGE_REMOVED = 50;
  private static final int MEDIUM_ORGANIZATIONS = 298;
  private static final int MEDIUM_MEMBERS = 60;
  private static final int LARGE_INVITATIONS = 3_000;
  private static final int MEDIUM_INVITATIONS = 5;
  private static final int LARGE_ACTIVE_PROJECTS = 20;
  private static final int LARGE_PROJECT_TASKS = 100;
  private static final int SMALL_PROJECT_TASKS = 3;

  /** Membros da organização grande que participam de todos os projetos dela. */
  private static final int LARGE_PARTICIPANTS = 5;

  /** Membros de cada organização média que participam de todos os projetos dela. */
  private static final int MEDIUM_PARTICIPANTS = 20;

  /**
   * Os projetos da organização grande de que o último membro dela participa, metade deles ativa.
   */
  private static final int ASSIGNED_PROJECTS = 4;

  private static final int MEDIUM_PROJECT_TASKS = 50;
  private static final int LARGE_PAYMENTS = 500;
  private static final int OTHER_PAYMENTS = 5;

  private static UUID large;
  private static UUID small;
  private static UUID ownerOfLarge;
  private static UUID participantOfLarge;

  /**
   * Semeado pelo superusuário e analisado pela dona das tabelas. O parâmetro do data source inicia
   * o contexto da aplicação antes da semeadura; as tabelas não dependem dele, porque o banco
   * compartilhado já chega migrado (GOV-36).
   */
  @BeforeAll
  static void seedOrganizationsOfDifferentSizes(@Autowired DataSource migratedApplicationDatabase)
      throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement()) {
      statement.execute(
          "create temporary table plan_org (n int primary key, id uuid not null default"
              + " gen_random_uuid())");
      statement.execute(
          "insert into plan_org (n) select n from generate_series(1, " + ORGANIZATIONS + ") n");
      statement.execute(
          "insert into public.tenants (id, slug, name) select id, 'plan-runtime-' || n || '-'"
              + " || substr(id::text, 1, 8), 'Plano ' || n from plan_org");
      // A organização 1 é grande, a 2 é pequena, as de 3 a 300 são médias, e as demais não têm
      // membro.
      statement.execute(
          "create temporary table plan_member (org int not null, n int not null, id uuid not null"
              + " default gen_random_uuid())");
      statement.execute(
          "insert into plan_member (org, n) select 1, n from generate_series(1, "
              + LARGE_MEMBERS
              + ") n");
      statement.execute(
          "insert into plan_member (org, n) select 2, n from generate_series(1, 3) n");
      statement.execute(
          "insert into plan_member (org, n) select o, n from generate_series(3, "
              + (2 + MEDIUM_ORGANIZATIONS)
              + ") o, generate_series(1, "
              + MEDIUM_MEMBERS
              + ") n");
      statement.execute(
          "insert into public.identities (id, issuer, subject) select id, '"
              + ISSUER
              + "', 'plan-runtime-' || id from plan_member");
      statement.execute(
          "insert into public.memberships (tenant_id, identity_id, role) select o.id, m.id,"
              + " case when m.n = 1 then 'OWNER' else 'MEMBER' end"
              + " from plan_member m join plan_org o on o.n = m.org");
      statement.execute(
          "update public.memberships set status = 'REVOKED', revoked_at = now()"
              + " where tenant_id = (select id from plan_org where n = 1) and identity_id in"
              + " (select id from plan_member where org = 1 and n between 2 and "
              + (LARGE_REMOVED + 1)
              + ")");
      statement.execute(
          "insert into public.provisioning_requests (identity_id, operation, idempotency_key,"
              + " payload_hash, organization_id) select m.id, 'organization.create',"
              + " gen_random_uuid()::text, repeat('0', 64), o.id"
              + " from plan_member m join plan_org o on o.n = m.org where m.n = 1");
      // Convites (ACC-03): muitos na organização grande, alguns em cada média, dois na pequena; com
      // um minuto entre eles, cada um enviado pelo OWNER da organização, e todos os endereços
      // distintos.
      statement.execute(
          "insert into public.invitations (tenant_id, id, email, role, token_hash, created_at,"
              + " expires_at, invited_by)"
              + " select o.id, gen_random_uuid(), 'p' || i || '-' || o.n || '@example.com', 'MEMBER',"
              + " decode(md5(random()::text) || md5(random()::text), 'hex'),"
              + " timestamptz '2026-01-01 00:00:00+00' + i * interval '1 minute',"
              + " timestamptz '2026-01-01 00:00:00+00' + i * interval '1 minute'"
              + " + interval '168 hours', m.id"
              + " from plan_org o join plan_member m on m.org = o.n and m.n = 1,"
              + " generate_series(1, case when o.n = 1 then "
              + LARGE_INVITATIONS
              + " when o.n = 2 then 2 else "
              + MEDIUM_INVITATIONS
              + " end) i");
      // Projetos e tarefas (WEB-05): os projetos ímpares da organização grande estão ativos, os
      // pares arquivados; todos os estados em rodízio, e prazo em uma tarefa a cada três.
      statement.execute(
          "create temporary table plan_project (org int not null, n int not null, tasks int not"
              + " null, id uuid not null default gen_random_uuid())");
      statement.execute(
          "insert into plan_project (org, n, tasks) select o.n, p, case when o.n = 1 then "
              + LARGE_PROJECT_TASKS
              + " when o.n = 2 then "
              + SMALL_PROJECT_TASKS
              + " else "
              + MEDIUM_PROJECT_TASKS
              + " end from plan_org o, generate_series(1, case when o.n = 1 then "
              + 2 * LARGE_ACTIVE_PROJECTS
              + " when o.n = 2 then 1 else 2 end) p where o.n <= "
              + (2 + MEDIUM_ORGANIZATIONS));
      statement.execute(
          "insert into public.projects (tenant_id, id, name, status, archived_at, created_by)"
              + " select o.id, p.id, 'Plano ' || p.n,"
              + " case when o.n = 1 and p.n % 2 = 0 then 'ARCHIVED' else 'ACTIVE' end,"
              + " case when o.n = 1 and p.n % 2 = 0 then now() end, m.id"
              + " from plan_project p join plan_org o on o.n = p.org"
              + " join plan_member m on m.org = p.org and m.n = 1");
      statement.execute(
          "insert into public.tasks (tenant_id, id, project_id, title, status, due_date,"
              + " created_by, created_at) select o.id, gen_random_uuid(), p.id, 'Plano ' || t,"
              + " (array['TODO','IN_PROGRESS','BLOCKED','DONE','CANCELED'])[1 + t % 5],"
              + " case when t % 3 = 0 then date '2026-12-01' + t end, m.id,"
              + " timestamptz '2026-01-01 00:00:00+00' + t * interval '1 minute'"
              + " from plan_project p join plan_org o on o.n = p.org"
              + " join plan_member m on m.org = p.org and m.n = 1, generate_series(1, p.tasks) t");
      // Pagamentos (PAY-02): o primeiro de cada organização está em aberto, e os outros foram
      // recusados.
      statement.execute(
          "insert into public.payments (tenant_id, id, requested_by, plan_code, period_days,"
              + " amount_cents, currency, method, status, provider, provider_reference,"
              + " idempotency_key, payload_hash, created_at)"
              + " select o.id, gen_random_uuid(), m.id, 'PRO', 30, 4990,"
              + " 'BRL', 'CREDIT_CARD', case when p = 1 then 'PROCESSING' else 'DECLINED' end,"
              + " 'SIMULATED', 'plan-runtime-charge-' || o.n || '-' || p,"
              + " 'plan-runtime-payment-' || p, repeat('0', 64),"
              + " timestamptz '2026-01-01 00:00:00+00' + p * interval '1 minute'"
              + " from plan_org o join plan_member m on m.org = o.n and m.n = 1,"
              + " generate_series(1, case when o.n = 1 then "
              + LARGE_PAYMENTS
              + " else "
              + OTHER_PAYMENTS
              + " end) p");
      // Na organização grande, o último membro participa dos primeiros projetos, e os que vêm antes
      // dele, de todos; nas médias, os primeiros membros participam de todos.
      statement.execute(
          "insert into public.project_members (tenant_id, project_id, identity_id)"
              + " select o.id, p.id, m.id from plan_project p"
              + " join plan_org o on o.n = p.org"
              + " join plan_member m on m.org = p.org and (p.org > 2 and m.n <= "
              + MEDIUM_PARTICIPANTS
              + " or p.org = 1 and (m.n = "
              + LARGE_MEMBERS
              + " and p.n <= "
              + ASSIGNED_PROJECTS
              + " or m.n between "
              + (LARGE_MEMBERS - LARGE_PARTICIPANTS)
              + " and "
              + (LARGE_MEMBERS - 1)
              + "))");
      try (ResultSet row =
          statement.executeQuery(
              "select (select id from plan_org where n = 1), (select id from plan_org where n = 2),"
                  + " (select id from plan_member where org = 1 and n = 1),"
                  + " (select id from plan_member where org = 1 and n = "
                  + LARGE_MEMBERS
                  + ")")) {
        row.next();
        large = row.getObject(1, UUID.class);
        small = row.getObject(2, UUID.class);
        ownerOfLarge = row.getObject(3, UUID.class);
        participantOfLarge = row.getObject(4, UUID.class);
      }
    }
    try (Connection migrator = PostgresTestDatabase.shared().connectAsMigrationRole();
        Statement statement = migrator.createStatement()) {
      statement.execute(
          "analyze public.tenants, public.memberships, public.identities,"
              + " public.provisioning_requests, public.invitations, public.projects,"
              + " public.project_members, public.tasks, public.payments,"
              + " public.payment_checks");
    }
    LOGGER.info("PostgreSQL under test: {}", serverVersion());
  }

  /** Ler uma organização ({@code ORG-03}) examina só a linha dela. */
  @Test
  void readingAnOrganizationExaminesItsOwnRow() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "select id, slug, name, status, version from public.tenants where id = ?",
            large);

    assertThat(plan.examined("tenants")).isEqualTo(1);
  }

  /** Renomear ({@code ORG-03}): a alteração protegida alcança uma linha; desfeita em seguida. */
  @Test
  void renamingAnOrganizationExaminesItsOwnRow() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "update public.tenants set name = 'Renomeada', version = version + 1"
                + " where id = ? and version = 0 and status = 'ACTIVE' returning version",
            large);

    assertThat(plan.examined("tenants")).isEqualTo(1);
  }

  /**
   * A visão de colaboração ({@code ACC-02}): uma página de 51 linhas para a organização grande, as
   * três linhas da pequena, e nunca uma linha de outra organização.
   */
  @Test
  void aPageOfCollaboratorsExaminesOnlyThatPageOfItsOrganization() throws SQLException {
    String firstPage =
        "select identity_id from public.memberships where tenant_id = ? and status = 'ACTIVE'"
            + " order by identity_id limit 51";

    Plan ofLarge = asRuntime(large, firstPage, large);
    Plan ofSmall = asRuntime(small, firstPage, small);

    assertThat(ofLarge.returned()).isEqualTo(51);
    assertThat(ofLarge.examined("memberships")).isLessThanOrEqualTo(51 + LARGE_REMOVED);
    assertThat(ofSmall.returned()).isEqualTo(3);
    assertThat(ofSmall.examined("memberships")).isEqualTo(3);
  }

  /**
   * O histórico de membros removidos ({@code ACC-02}) filtra a situação dentro da faixa de chaves
   * da organização: examina até todas as memberships dela, e nunca as de outra. Medido na maior
   * organização destes dados, este é o custo conhecido e registrado na documentação; um índice por
   * situação só se justificaria com organizações muito maiores.
   */
  @Test
  void theHistoryOfRemovedMembersStaysInsideTheOrganization() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "select identity_id, role, status, created_at, revoked_at from public.memberships"
                + " where tenant_id = ? and status = 'REVOKED' order by identity_id limit 51",
            large);

    assertThat(plan.returned()).isEqualTo(LARGE_REMOVED);
    assertThat(plan.examined("memberships")).isLessThanOrEqualTo(LARGE_MEMBERS);
  }

  /**
   * O tamanho da visão de colaboração ({@code WEB-05}): a contagem percorre as memberships da
   * organização, inclusive as removidas, e nenhuma de outra.
   */
  @Test
  void countingTheActiveMembersStaysInsideTheOrganization() throws SQLException {
    String count =
        "select count(*) from public.memberships where tenant_id = ? and status = 'ACTIVE'";

    assertThat(asRuntime(large, count, large).examined("memberships"))
        .isLessThanOrEqualTo(LARGE_MEMBERS);
    assertThat(asRuntime(small, count, small).examined("memberships")).isEqualTo(3);
  }

  /**
   * Os indicadores do resumo ({@code WEB-05}) examinam os projetos da organização e, no pior caso,
   * todas as tarefas dela: o PostgreSQL escolhe entre percorrer os projetos ativos um a um e ler de
   * uma vez as tarefas da organização. Nunca uma linha de outra organização, e é por isso que
   * nenhum índice próprio foi criado para eles.
   */
  @Test
  void theIndicatorsStayInsideTheOrganization() throws SQLException {
    String indicators = indicatorsOf("");

    Plan ofLarge = asRuntime(large, indicators, large, large);
    Plan ofSmall = asRuntime(small, indicators, small, small);

    assertThat(ofLarge.returned()).isEqualTo(1);
    assertThat(ofLarge.examined("projects")).isEqualTo(2 * LARGE_ACTIVE_PROJECTS);
    assertThat(ofLarge.examined("tasks"))
        .isBetween(
            (long) LARGE_ACTIVE_PROJECTS * LARGE_PROJECT_TASKS,
            2L * LARGE_ACTIVE_PROJECTS * LARGE_PROJECT_TASKS);
    assertThat(ofSmall.examined("projects")).isEqualTo(1);
    assertThat(ofSmall.examined("tasks")).isEqualTo(SMALL_PROJECT_TASKS);
  }

  /**
   * Os mesmos indicadores para quem só lê os projetos de que participa, que é o que três dos cinco
   * papéis recebem: a participação é mais uma condição sobre os projetos, e nunca faz a instrução
   * sair da organização.
   */
  @Test
  void theIndicatorsOfAParticipantStayInsideTheOrganization() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            indicatorsOf(
                " and exists (select 1 from public.project_members pm where pm.tenant_id ="
                    + " p.tenant_id and pm.project_id = p.id and pm.identity_id = ?)"),
            large,
            participantOfLarge,
            large);

    int projects = 2 * LARGE_ACTIVE_PROJECTS;
    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("project_members"))
        .isBetween(
            (long) ASSIGNED_PROJECTS, (long) LARGE_PARTICIPANTS * projects + ASSIGNED_PROJECTS);
    assertThat(plan.examined("projects")).isBetween((long) ASSIGNED_PROJECTS, (long) projects);
    assertThat(plan.examined("tasks"))
        .isBetween(
            (long) ASSIGNED_PROJECTS / 2 * LARGE_PROJECT_TASKS,
            (long) projects * LARGE_PROJECT_TASKS);
  }

  /** A instrução do resumo, com {@code readable} como a condição sobre os projetos. */
  private static String indicatorsOf(String readable) {
    return """
    with visible as (select p.id, p.status from public.projects p where p.tenant_id = ?%s)
    select (select count(*) from visible where status = 'ACTIVE') as active_projects,
           (select count(*) from visible where status = 'ARCHIVED') as archived_projects,
           count(*) filter (where t.status = 'TODO') as todo,
           count(*) filter (where t.status = 'IN_PROGRESS') as in_progress,
           count(*) filter (where t.status = 'BLOCKED') as blocked,
           count(*) filter (where t.status = 'DONE') as done,
           count(*) filter (where t.status = 'CANCELED') as canceled,
           count(*) filter (where t.due_date < date '2026-12-28'
                              and t.status in ('TODO', 'IN_PROGRESS', 'BLOCKED')) as overdue
      from visible v
      join public.tasks t on t.tenant_id = ? and t.project_id = v.id
     where v.status = 'ACTIVE'
    """
        .formatted(readable);
  }

  /** O catálogo de planos ({@code ENT-01}) tem duas linhas: medido, sem limite. */
  @Test
  void thePlanCatalogIsReadByCode() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "select code, active_project_limit, requires_payment from public.plans where code = ?",
            "FREE");

    assertThat(plan.returned()).isEqualTo(1);
  }

  /**
   * A consulta de idempotência ({@code ORG-02}) com a role que a executa dentro da função security
   * definer: uma linha entre mil, pela chave única.
   */
  @Test
  void theIdempotencyLookupExaminesOneRecord() throws SQLException {
    String key;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select idempotency_key from public.provisioning_requests where identity_id = ?")) {
      statement.setObject(1, ownerOfLarge);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        key = row.getString(1);
      }
    }

    Plan plan =
        asLookupRole(
            "select r.payload_hash, r.organization_id from public.provisioning_requests r"
                + " where r.identity_id = ? and r.operation = 'organization.create'"
                + " and r.idempotency_key = ?",
            ownerOfLarge,
            key);

    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("provisioning_requests")).isEqualTo(1);
  }

  /**
   * Uma página de convites ({@code ACC-03}), dos mais novos aos mais antigos, examina só aquela
   * página da organização dela, na primeira página e depois de um cursor: as instruções são as do
   * próprio repositório.
   */
  @Test
  void aPageOfInvitationsExaminesOnlyThatPageOfItsOrganization() throws SQLException {
    String firstPage =
        "select tenant_id, id, email, role, status, invited_by, created_at, expires_at"
            + " from public.invitations where tenant_id = ?"
            + " order by created_at desc, id desc limit 51";
    String nextPage =
        "select tenant_id, id, email, role, status, invited_by, created_at, expires_at"
            + " from public.invitations where tenant_id = ? and (created_at, id) < (?, ?)"
            + " order by created_at desc, id desc limit 51";

    Plan ofLarge = asRuntime(large, firstPage, large);
    Plan ofSmall = asRuntime(small, firstPage, small);
    Plan afterCursor =
        asRuntime(
            large,
            nextPage,
            large,
            OffsetDateTime.parse("2026-01-02T00:00:00Z"),
            UUID.fromString("ffffffff-ffff-4fff-bfff-ffffffffffff"));

    assertThat(ofLarge.returned()).isEqualTo(51);
    assertThat(ofLarge.examined("invitations")).isLessThanOrEqualTo(51);
    assertThat(ofSmall.returned()).isEqualTo(2);
    assertThat(ofSmall.examined("invitations")).isEqualTo(2);
    assertThat(afterCursor.returned()).isEqualTo(51);
    assertThat(afterCursor.examined("invitations")).isLessThanOrEqualTo(51);
  }

  /**
   * Liberar um endereço cujo convite pendente expirou ({@code ACC-03}) examina no máximo aquela
   * linha, pelo índice de um pendente por endereço, seja qual for o tamanho da organização.
   */
  @Test
  void freeingAnExpiredAddressExaminesOneInvitation() throws SQLException {
    Plan plan =
        asRuntime(
            large,
            "update public.invitations set status = 'EXPIRED' where tenant_id = ? and email = ?"
                + " and status = 'PENDING' and expires_at <= ?",
            large,
            "p1500-1@example.com",
            OffsetDateTime.parse("2027-01-01T00:00:00Z"));

    assertThat(plan.examined("invitations")).isLessThanOrEqualTo(1);
  }

  /**
   * O que uma compra procura antes e depois de inserir ({@code PAY-02}): o pagamento de uma chave e
   * o pagamento em aberto da organização, cada um uma linha pelo próprio índice único, por mais
   * pagamentos que a organização tenha tido.
   */
  @Test
  void thePaymentOfAKeyAndTheOpenPaymentAreOneRowEach() throws SQLException {
    Plan ofKey =
        asRuntime(
            large,
            "select id, status, payload_hash from public.payments"
                + " where tenant_id = ? and idempotency_key = ?",
            large,
            "plan-runtime-payment-250");
    Plan open =
        asRuntime(
            large,
            "select id, status, version from public.payments where tenant_id = ?"
                + " and status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')",
            large);

    assertThat(ofKey.returned()).isEqualTo(1);
    assertThat(ofKey.examined("payments")).isEqualTo(1);
    assertThat(open.returned()).isEqualTo(1);
    assertThat(open.examined("payments")).isEqualTo(1);
  }

  /**
   * O histórico de pagamentos ({@code PAY-10}): a primeira página e uma do meio leem, na ordem do
   * índice, as linhas que mostram e a que diz se há outra página, por mais pagamentos que a
   * organização tenha tido.
   */
  @Test
  void aPageOfThePaymentHistoryReadsOnlyThatPage() throws SQLException {
    String history =
        "select id, plan_code, method, status, amount_cents, currency, period_days, expires_at,"
            + " confirmed_at, created_at from public.payments where tenant_id = ?%s"
            + " order by created_at desc, id desc limit 51";
    Plan first = asRuntime(large, history.formatted(""), large);
    Plan middle =
        asRuntime(
            large,
            history.formatted(" and (created_at, id) < (?, ?)"),
            large,
            OffsetDateTime.parse("2026-01-01T04:10:00Z"),
            UUID.fromString("00000000-0000-4000-8000-000000000000"));

    for (Plan page : List.of(first, middle)) {
      assertThat(page.returned()).isEqualTo(51);
      assertThat(page.examined("payments")).isEqualTo(51);
    }
  }

  /**
   * O que aconteceu com o dinheiro de uma página ({@code PAY-10}): com uma divergência, o
   * tratamento dela e uma devolução em todo pagamento de toda organização, o que nenhuma plataforma
   * verá, só são lidas as linhas dos pagamentos da página.
   */
  @Test
  void whatHappenedToTheMoneyOfAPageReadsOnlyThatPage() throws SQLException {
    String everyPaymentDiverged =
        """
        insert into public.payment_divergences (tenant_id, id, payment_id, provider_reference,
                                                amount_cents, currency, reason)
          select tenant_id, gen_random_uuid(), id, 'PLAN-1', 4990, 'BRL', 'LATE_PAYMENT'
            from public.payments where idempotency_key like 'plan-runtime-payment-%';
        insert into public.platform_operators (id, handle, db_login)
          values (gen_random_uuid(), 'plan-operator', 'plan_operator');
        insert into public.payment_treatments (tenant_id, id, payment_id, kind, divergence_id,
                                               outcome, operator_id, reference, treated_at)
          select d.tenant_id, gen_random_uuid(), d.payment_id, k.kind,
                 case when k.kind = 'DIVERGENCE' then d.id end,
                 case when k.kind = 'DIVERGENCE' then 'MONEY_RETURNED' end,
                 (select id from public.platform_operators where handle = 'plan-operator'),
                 'PLAN-TEST-1', now()
            from public.payment_divergences d,
                 (values ('DIVERGENCE'), ('REFUND'), ('NOT_CHARGED')) k (kind)
           where d.provider_reference = 'PLAN-1';
        analyze public.payment_divergences, public.payment_treatments
        """;
    List<Object> page = new ArrayList<>(List.of(large));
    page.addAll(paymentsOfLarge(51));
    String inPage = " in (" + String.join(", ", Collections.nCopies(51, "?")) + ")";

    Plan divergences =
        asRuntimeAfter(
            everyPaymentDiverged,
            large,
            "select d.payment_id, d.reason, d.amount_cents, d.currency, d.detected_at, t.outcome,"
                + " t.treated_at from public.payment_divergences d"
                + " left join public.payment_treatments t"
                + " on t.tenant_id = d.tenant_id and t.divergence_id = d.id"
                + " where d.tenant_id = ? and d.payment_id"
                + inPage
                + " order by d.detected_at, d.id",
            page.toArray());
    Plan reversals =
        asRuntimeAfter(
            everyPaymentDiverged,
            large,
            "select payment_id, kind, treated_at from public.payment_treatments"
                + " where tenant_id = ? and payment_id"
                + inPage
                + " and kind in ('REFUND', 'CHARGEBACK') order by treated_at, kind",
            page.toArray());

    assertThat(divergences.returned()).isEqualTo(51);
    assertThat(divergences.examined("payment_divergences")).isEqualTo(51);
    assertThat(divergences.examined("payment_treatments")).isEqualTo(51);
    assertThat(reversals.returned()).isEqualTo(51);
    assertThat(reversals.examined("payment_treatments")).isEqualTo(51);
  }

  /**
   * Mudar um pagamento ({@code PAY-02}) examina só a linha dele, uma vez para saber em que estado
   * estava e outra para mudá-la; desfeito em seguida.
   */
  @Test
  void changingAPaymentExaminesItsOwnRow() throws SQLException {
    UUID payment = openPaymentOfLarge();

    Plan plan =
        asRuntime(
            large,
            "update public.payments set status = 'CANCELED', pix_code = null"
                + " from (select status as previous_status from public.payments"
                + " where tenant_id = ? and id = ?) before"
                + " where tenant_id = ? and id = ? and version = 0"
                + " returning previous_status, version",
            large,
            payment,
            large,
            payment);

    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("payments")).isEqualTo(2);
  }

  /**
   * O que a reconciliação pergunta a cada dez segundos ({@code PAY-06}), de todas as organizações
   * de uma vez: só são lidas as consultas que ela vai devolver, na ordem do índice, entre muitas
   * outras que estão na hora e todas as que não estão.
   */
  @Test
  void findingThePaymentsToAskAboutReadsOnlyTheOnesReturned() throws SQLException {
    Plan plan =
        asLookupRoleAfter(
            "update public.payment_checks c set next_check_at = case"
                + " when p.status = 'PROCESSING' then now() - interval '1 minute' end"
                + " from public.payments p"
                + " where (p.tenant_id, p.id) = (c.tenant_id, c.payment_id)",
            "select c.tenant_id, c.payment_id from public.payment_checks c"
                + " where c.next_check_at <= statement_timestamp()"
                + " order by c.next_check_at limit least(?, 100)",
            20);

    assertThat(plan.returned()).isEqualTo(20);
    assertThat(plan.examined("payment_checks")).isEqualTo(20);
  }

  /**
   * Quantos pagamentos estão sem desfecho há tempo demais ({@code PAY-06}): são lidos os que ainda
   * estão em aberto, no máximo um por organização, por mais pagamentos que já tenham sido feitos.
   */
  @Test
  void countingTheOverduePaymentsReadsOnlyTheOpenOnes() throws SQLException {
    long open;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet row =
            statement.executeQuery(
                "select count(*) from public.payments"
                    + " where status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')")) {
      row.next();
      open = row.getLong(1);
    }

    Plan plan =
        asLookupRole(
            "select count(*) from public.payments p"
                + " where p.status in ('CREATED', 'AWAITING_PAYMENT', 'PROCESSING')"
                + " and coalesce(p.expires_at, p.created_at)"
                + " < statement_timestamp() - interval '15 minutes'");

    assertThat(plan.examined("payments")).isEqualTo(open);
  }

  /**
   * O que o registro dos planos que terminaram pergunta a cada minuto ({@code PAY-06}), de todas as
   * organizações de uma vez: só são lidos os períodos com que ele responde, na ordem do índice. As
   * bases FREE, os períodos que ainda correm e o histórico não atrapalham.
   */
  @Test
  void findingThePlansThatEndedReadsOnlyTheOnesReturned() throws SQLException {
    Plan plan =
        asLookupRoleAfter(
            """
            insert into public.subscriptions (tenant_id, id, plan_code)
              select id, gen_random_uuid(), 'FREE' from public.tenants
               where slug like 'plan-runtime-%';
            insert into public.subscriptions
                (tenant_id, id, plan_code, payment_id, starts_at, ends_at, expiration_recorded_at)
              select tenant_id, gen_random_uuid(), 'PRO', id, created_at,
                     case when status = 'PROCESSING' and id::text < '8' then now() + interval '9 days'
                          else created_at + interval '30 days' end,
                     case when status = 'DECLINED' then created_at + interval '31 days' end
                from public.payments where idempotency_key like 'plan-runtime-payment-%';
            analyze public.subscriptions
            """,
            "select s.tenant_id from public.subscriptions s"
                + " where s.status = 'ACTIVE' and s.expiration_recorded_at is null"
                + " and s.ends_at <= statement_timestamp()"
                + " order by s.ends_at limit least(?, 100)",
            100);

    assertThat(plan.returned()).isEqualTo(100);
    assertThat(plan.examined("subscriptions")).isEqualTo(100);
  }

  /**
   * O que cada notificação do provedor pergunta ({@code PAY-05}), pela cobrança e pelo nosso
   * próprio identificador: é lido um pagamento, entre os de todas as organizações. É o provedor que
   * decide a frequência disto; quem não consegue provar que é ele não chega aqui.
   *
   * <p>O que o limite não vê: sem um índice que comece pelo identificador, o PostgreSQL percorre a
   * chave primária inteira e ainda informa uma linha. Esse índice é provado pelo que mais ele faz,
   * que é recusar o mesmo identificador duas vezes ({@code PaymentNotificationIntegrationTest}).
   */
  @Test
  void findingThePaymentOfANotificationExaminesOneRow() throws SQLException {
    UUID payment = openPaymentOfLarge();

    Plan byCharge =
        asLookupRole(
            "select p.tenant_id, p.id from public.payments p"
                + " where p.provider = ? and p.provider_reference = ?",
            "SIMULATED",
            "plan-runtime-charge-1-1");
    Plan byIdentifier =
        asLookupRole(
            "select p.tenant_id, p.id from public.payments p where p.id = ? and p.provider = ?",
            payment,
            "SIMULATED");

    for (Plan plan : List.of(byCharge, byIdentifier)) {
      assertThat(plan.returned()).isEqualTo(1);
      assertThat(plan.examined("payments")).isEqualTo(1);
    }
  }

  /** Tomar a consulta de um pagamento ({@code PAY-06}) examina só a linha dela. */
  @Test
  void takingTheCheckOfAPaymentExaminesItsOwnRow() throws SQLException {
    UUID payment = openPaymentOfLarge();

    Plan plan =
        asRuntime(
            large,
            "select payment_id from public.payment_checks where tenant_id = ? and payment_id = ?"
                + " for update skip locked",
            large,
            payment);

    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("payment_checks")).isEqualTo(1);
  }

  /**
   * A consulta do aceite ({@code ACC-04}) encontra um convite pelo SHA-256 do token dele, pelo
   * índice único, com a role que executa o corpo da função, entre todos os convites de todas as
   * organizações.
   */
  @Test
  void theAcceptanceLookupExaminesOneInvitation() throws SQLException {
    byte[] hash;
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select token_hash from public.invitations where tenant_id = ? limit 1")) {
      statement.setObject(1, large);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        hash = row.getBytes(1);
      }
    }

    Plan plan =
        asLookupRole(
            "select i.tenant_id, i.id from public.invitations i where i.token_hash = ?", hash);

    assertThat(plan.returned()).isEqualTo(1);
    assertThat(plan.examined("invitations")).isEqualTo(1);
  }

  /** Os últimos {@code count} pagamentos da organização grande, como o histórico dela os mostra. */
  private static List<UUID> paymentsOfLarge(int count) throws SQLException {
    return PaymentFixture.texts(
            "select id from public.payments where tenant_id = ?"
                + " order by created_at desc, id desc limit ?",
            large,
            count)
        .stream()
        .map(UUID::fromString)
        .toList();
  }

  /** O único pagamento da organização grande que não tem desfecho. */
  private static UUID openPaymentOfLarge() throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select id from public.payments where tenant_id = ? and status = 'PROCESSING'")) {
      statement.setObject(1, large);
      try (ResultSet row = statement.executeQuery()) {
        row.next();
        return row.getObject(1, UUID.class);
      }
    }
  }

  /**
   * {@code EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON)} com a role de runtime, em uma transação
   * vinculada a {@code organization} e desfeita: a alteração medida acima não muda nada.
   */
  private static Plan asRuntime(UUID organization, String sql, Object... parameters)
      throws SQLException {
    PostgresTestDatabase database = PostgresTestDatabase.shared();
    try (Connection runtime =
        DriverManager.getConnection(
            database.jdbcUrl(), PostgresTestDatabase.RUNTIME_ROLE, database.runtimePassword())) {
      runtime.setAutoCommit(false);
      try (PreparedStatement bind =
          runtime.prepareStatement("select set_config('app.tenant_id', ?, true)")) {
        bind.setString(1, organization.toString());
        bind.executeQuery().close();
      }
      Plan plan = explain(runtime, sql, parameters);
      runtime.rollback();
      return plan;
    }
  }

  /** O mesmo, sobre dados que só esta transação vê: nenhum outro teste os encontra mudados. */
  private static Plan asRuntimeAfter(
      String preparation, UUID organization, String sql, Object... parameters) throws SQLException {
    return asRoleAfter(
        preparation + ";\nselect set_config('app.tenant_id', '%s', true)".formatted(organization),
        PostgresTestDatabase.RUNTIME_ROLE,
        sql,
        parameters);
  }

  /** Com a role de consulta, que executa o corpo das funções security definer. */
  private static Plan asLookupRole(String sql, Object... parameters) throws SQLException {
    return asLookupRoleAfter("select 1", sql, parameters);
  }

  /** O mesmo, sobre dados que só esta transação vê. */
  private static Plan asLookupRoleAfter(String preparation, String sql, Object... parameters)
      throws SQLException {
    return asRoleAfter(preparation, PostgresTestDatabase.LOOKUP_ROLE, sql, parameters);
  }

  private static Plan asRoleAfter(
      String preparation, String asRole, String sql, Object... parameters) throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser()) {
      superuser.setAutoCommit(false);
      try (Statement role = superuser.createStatement()) {
        role.execute(preparation);
        role.execute("set local role " + asRole);
      }
      Plan plan = explain(superuser, sql, parameters);
      superuser.rollback();
      return plan;
    }
  }

  private static Plan explain(Connection connection, String sql, Object... parameters)
      throws SQLException {
    try (PreparedStatement explain =
        connection.prepareStatement("explain (analyze, buffers, format json) " + sql)) {
      for (int index = 0; index < parameters.length; index++) {
        explain.setObject(index + 1, parameters[index]);
      }
      try (ResultSet row = explain.executeQuery()) {
        row.next();
        JsonNode root = JSON.readTree(row.getString(1)).get(0);
        LOGGER.info("Plan of [{}]:\n{}", sql, root.toPrettyString());
        return new Plan(root.get("Plan"));
      }
    }
  }

  private static String serverVersion() throws SQLException {
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        Statement statement = superuser.createStatement();
        ResultSet row = statement.executeQuery("select version()")) {
      row.next();
      return row.getString(1);
    }
  }

  /** Um plano executado, lido da saída JSON do PostgreSQL. */
  private record Plan(JsonNode top) {

    /** Linhas produzidas pelo nó do topo, por repetição. */
    long returned() {
      return top.get("Actual Rows").asLong() * top.get("Actual Loops").asLong();
    }

    /**
     * Linhas que uma leitura de {@code table} olhou: as produzidas mais as removidas por um filtro
     * ou por uma nova verificação do índice, em todas as repetições, somadas em toda leitura
     * daquela tabela no plano.
     */
    long examined(String table) {
      return examined(top, table);
    }

    private static long examined(JsonNode node, String table) {
      long total = 0;
      // Só nós de leitura olham linhas; um nó ModifyTable também cita a tabela, mas só escreve.
      if (node.path("Node Type").asString("").endsWith("Scan")
          && node.has("Relation Name")
          && table.equals(node.get("Relation Name").asString())) {
        long perLoop =
            node.get("Actual Rows").asLong()
                + node.path("Rows Removed by Filter").asLong(0)
                + node.path("Rows Removed by Index Recheck").asLong(0);
        total += perLoop * node.get("Actual Loops").asLong();
      }
      for (JsonNode child : node.path("Plans")) {
        total += examined(child, table);
      }
      return total;
    }
  }
}
