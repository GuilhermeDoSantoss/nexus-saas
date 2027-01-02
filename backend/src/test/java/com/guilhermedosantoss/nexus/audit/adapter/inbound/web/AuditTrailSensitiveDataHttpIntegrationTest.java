package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.testsupport.BrowserSession;
import com.guilhermedosantoss.nexus.testsupport.IntegrationTest;
import com.guilhermedosantoss.nexus.testsupport.PostgresTestDatabase;
import com.guilhermedosantoss.nexus.testsupport.TestIdentityProvider;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.json.JsonMapper;

/**
 * Nenhum dado pessoal ou secreto chega à trilha de auditoria pelos fluxos reais (AUD-04). Por HTTP,
 * com os casos de uso reais: uma organização cujo nome é o de uma pessoa, um convite para um
 * endereço de e-mail com o token dele, o aceite pela pessoa convidada, um projeto cujo nome e
 * descrição levam um número de cartão e um e-mail, e uma tarefa cujo título e descrição levam um
 * telefone e uma senha. Cada um desses valores é depois procurado em toda coluna de todo evento da
 * organização e na resposta da consulta da trilha: nenhum pode aparecer, e os próprios eventos têm
 * de estar lá.
 */
@IntegrationTest
class AuditTrailSensitiveDataHttpIntegrationTest {

  private static final JsonMapper JSON = JsonMapper.builder().build();

  private static final String ORGANIZATION_NAME = "Clinica Ana Souza";
  private static final String INVITEE_EMAIL = "bruno.lima.auditoria@example.com";
  private static final String PROJECT_NAME = "Cartao 4111 1111 1111 1111";
  private static final String PROJECT_DESCRIPTION = "Contato carla.dias@example.com";
  private static final String TASK_TITLE = "Ligar para Daniel 11 99999-0000";
  private static final String TASK_DESCRIPTION = "senha provisoria Segredo#2026";

  private final int port;
  private final TestIdentityProvider identityProvider = TestIdentityProvider.shared();

  AuditTrailSensitiveDataHttpIntegrationTest(@Value("${local.server.port}") int port) {
    this.port = port;
  }

  @Test
  void namesEmailsTokensAndFreeTextNeverReachTheTrail() throws SQLException {
    BrowserSession owner = new BrowserSession(port);
    assertThat(owner.signIn(identityProvider, "owner-" + UUID.randomUUID()).statusCode())
        .isEqualTo(302);
    HttpResponse<String> created =
        post(
            owner,
            "/app/api/v1/organizations",
            Map.of("Idempotency-Key", UUID.randomUUID().toString()),
            "{\"name\":\"" + ORGANIZATION_NAME + "\",\"slug\":\"audit-" + suffix() + "\"}");
    assertThat(created.statusCode()).as(created.body()).isEqualTo(201);
    String tenant = JSON.readTree(created.body()).get("id").asString();
    String base = "/app/api/v1/organizations/" + tenant;

    HttpResponse<String> invited =
        post(
            owner,
            base + "/invitations",
            Map.of(),
            "{\"email\":\"" + INVITEE_EMAIL + "\",\"role\":\"MEMBER\"}");
    assertThat(invited.statusCode()).as(invited.body()).isEqualTo(201);
    String token = JSON.readTree(invited.body()).get("token").asString();

    BrowserSession invitee = new BrowserSession(port);
    invitee.signInWithEmail(identityProvider, "invitee-" + UUID.randomUUID(), INVITEE_EMAIL, true);
    HttpResponse<String> accepted =
        post(invitee, "/app/api/v1/invitations/accept", Map.of(), "{\"token\":\"" + token + "\"}");
    assertThat(accepted.statusCode()).as(accepted.body()).isBetween(200, 204);

    HttpResponse<String> project =
        post(
            owner,
            base + "/projects",
            Map.of(),
            "{\"name\":\"" + PROJECT_NAME + "\",\"description\":\"" + PROJECT_DESCRIPTION + "\"}");
    assertThat(project.statusCode()).as(project.body()).isEqualTo(201);
    String projectId = JSON.readTree(project.body()).get("id").asString();
    HttpResponse<String> task =
        post(
            owner,
            base + "/projects/" + projectId + "/tasks",
            Map.of(),
            "{\"title\":\"" + TASK_TITLE + "\",\"description\":\"" + TASK_DESCRIPTION + "\"}");
    assertThat(task.statusCode()).as(task.body()).isEqualTo(201);

    List<String> stored = storedEvents(tenant);
    assertThat(stored)
        .as("the flow was audited")
        .anyMatch(row -> row.startsWith("organization.provisioned "))
        .anyMatch(row -> row.startsWith("invitation.created "))
        .anyMatch(row -> row.startsWith("invitation.accepted "))
        .anyMatch(row -> row.startsWith("project.created "))
        .anyMatch(row -> row.startsWith("task.created "));
    String trail = String.join("\n", stored) + "\n" + owner.get(base + "/audit?limit=100").body();
    for (String sensitive :
        List.of(
            ORGANIZATION_NAME,
            "Ana Souza",
            INVITEE_EMAIL,
            token,
            // Trechos escolhidos para não poderem ocorrer por acaso nos identificadores e instantes
            // que a trilha guarda legitimamente: uma sequência curta de algarismos, como "4111" ou
            // "99999", também aparece dentro de UUIDs aleatórios (cerca de uma execução em cem); um
            // espaço ou uma sequência de 16 algarismos, nunca.
            "4111 1111",
            "4111111111111111",
            PROJECT_DESCRIPTION,
            "carla.dias",
            TASK_TITLE,
            "99999-0000",
            "Segredo",
            "@")) {
      assertThat(trail).as("the trail must not contain %s", sensitive).doesNotContain(sensitive);
    }
  }

  private static HttpResponse<String> post(
      BrowserSession browser, String path, Map<String, String> extraHeaders, String body) {
    browser.get(BrowserSession.SESSION_PATH);
    Map<String, String> headers = new java.util.HashMap<>(extraHeaders);
    headers.put(
        BrowserSession.CSRF_HEADER, browser.cookie(BrowserSession.CSRF_COOKIE).orElseThrow());
    return browser.send("POST", path, headers, body);
  }

  // Toda coluna de todo evento da organização, como o administrador do banco as lê.
  private static List<String> storedEvents(String tenant) throws SQLException {
    List<String> rows = new ArrayList<>();
    try (Connection superuser = PostgresTestDatabase.shared().connectAsSuperuser();
        PreparedStatement statement =
            superuser.prepareStatement(
                "select action || ' ' || resource_type || ' ' || resource_id || ' '"
                    + " || actor_identity_id || ' ' || coalesce(correlation_id, '') || ' '"
                    + " || coalesce(previous_role, '') || ' ' || coalesce(new_role, '')"
                    + " from public.audit_events where tenant_id = ?::uuid")) {
      statement.setString(1, tenant);
      try (ResultSet result = statement.executeQuery()) {
        while (result.next()) {
          rows.add(result.getString(1));
        }
      }
    }
    return rows;
  }

  private static String suffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
