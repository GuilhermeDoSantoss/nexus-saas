package com.guilhermedosantoss.nexus.access.domain.authorization;

import static com.guilhermedosantoss.nexus.access.domain.authorization.Condition.ASSIGNED_TO_PROJECT;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Condition.GRANTED_ROLE_IS_NOT_OWNER;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Condition.RESPONSIBLE_FOR_TASK;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Condition.TARGET_IS_NOT_OWNER;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Rule.allow;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Rule.allowIf;
import static com.guilhermedosantoss.nexus.access.domain.authorization.Rule.deny;

import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * Qual papel pode fazer qual ação dentro da sua organização ({@code ACC-01}): o único lugar onde
 * isso é decidido.
 *
 * <p><b>Origem.</b> O alcance de cada papel decidido na {@code GOV-16} e as notas N1 a N6 da matriz
 * de acesso ({@code docs/product/ACCESS_CONTROL_MATRIX.md}), refinados pelas decisões de produto da
 * {@code GOV-25} sobre o que a {@code GOV-16} deixou em aberto: quem lista membros e em qual visão,
 * todo membro lê as informações operacionais do plano, um OWNER pode conceder OWNER, um MEMBER
 * continua sem criar tarefas, e um ADMIN continua sem ler pagamentos. O que não está escrito aqui é
 * negado.
 *
 * <p><b>Forma.</b> Uma linha por permissão, uma célula explícita por papel, escritas como tabela.
 * Não há hierarquia de papéis nem herança: um OWNER só pode fazer algo porque a célula dele diz,
 * não porque "está acima" de outro papel, e nada é derivado da ordem das constantes do enum. A
 * construção falha se uma permissão não tem linha ou se uma linha não tem um papel, então uma ação
 * nova ou um papel novo não pode ser concedido por omissão.
 *
 * <p><b>Condições.</b> Uma célula condicional só permite a ação quando todas as condições valem
 * para os fatos que o caso de uso conferiu. Fatos ausentes não atendem a nada.
 *
 * <p>É imutável e pode ser usada por várias threads; uma decisão são duas consultas a mapas e no
 * máximo duas conferências de fatos, sem alocação.
 */
public final class RolePermissionMatrix {

  private static final RolePermissionMatrix STANDARD = buildStandard();

  private final Map<Permission, Map<TenantRole, Rule>> rows;

  /**
   * Valida e congela uma tabela completa.
   *
   * @throws IllegalStateException se uma permissão não tem linha ou uma linha não classifica todos
   *     os papéis
   */
  RolePermissionMatrix(Map<Permission, Map<TenantRole, Rule>> rows) {
    for (Permission permission : Permission.values()) {
      Map<TenantRole, Rule> row = rows.get(permission);
      if (row == null) {
        throw new IllegalStateException("Permission without a row in the matrix: " + permission);
      }
      for (TenantRole role : TenantRole.values()) {
        if (row.get(role) == null) {
          throw new IllegalStateException(
              "Permission " + permission + " does not classify role " + role);
        }
      }
    }
    Map<Permission, Map<TenantRole, Rule>> frozen = new EnumMap<>(Permission.class);
    rows.forEach((permission, row) ->
        frozen.put(permission, Collections.unmodifiableMap(new EnumMap<>(row))));
    this.rows = Collections.unmodifiableMap(frozen);
  }

  /** A matriz da plataforma. */
  public static RolePermissionMatrix standard() {
    return STANDARD;
  }

  /**
   * A decisão para {@code role} fazer {@code permission} num recurso descrito por {@code facts}.
   *
   * @throws NullPointerException se algum argumento for nulo
   */
  public AuthorizationDecision decide(TenantRole role, Permission permission, ResourceFacts facts) {
    Objects.requireNonNull(role, "role");
    Objects.requireNonNull(permission, "permission");
    Objects.requireNonNull(facts, "facts");
    return rows.get(permission).get(role).decide(facts);
  }

  // Ordem das colunas de toda linha: OWNER, ADMIN, MANAGER, MEMBER, VIEWER.
  private static RolePermissionMatrix buildStandard() {
    Map<Permission, Map<TenantRole, Rule>> rows = new EnumMap<>(Permission.class);

    // Organização, plano e pagamentos: só o OWNER (GOV-16), menos as informações operacionais do
    // plano, que todo membro lê (GOV-25, decisão B), e a trilha de auditoria, que o OWNER e o ADMIN
    // leem. Os pagamentos ficam com o OWNER (GOV-25, decisão E). Todo membro lê os dados básicos da
    // organização, a projeção que a lista das suas organizações já lhe mostra (UC-ORG-02, ORG-03);
    // só o OWNER os altera (FR-ORG-06).
    row(rows, Permission.ORGANIZATION_READ, allow(), allow(), allow(), allow(), allow());
    row(rows, Permission.ORGANIZATION_UPDATE_SETTINGS, allow(), deny(), deny(), deny(), deny());
    row(rows, Permission.PLAN_READ_USAGE, allow(), allow(), allow(), allow(), allow());
    row(rows, Permission.PLAN_SUBSCRIBE, allow(), deny(), deny(), deny(), deny());
    row(rows, Permission.PAYMENT_READ, allow(), deny(), deny(), deny(), deny());
    row(rows, Permission.AUDIT_READ, allow(), allow(), deny(), deny(), deny());

    // Membros e convites (N1, N2, N3). Um ADMIN nunca age sobre um OWNER e nunca concede OWNER. Um
    // OWNER pode conceder OWNER: uma organização pode ter vários (GOV-25, decisão C). A invariante
    // do último OWNER não é uma célula: quem a impõe é o caso de uso que altera as memberships,
    // dentro da transação dele e sob lock (ACC-02). Listar não é administrar: o MANAGER vê papéis e
    // situação, o MEMBER só a visão de colaboração, e o VIEWER nenhuma das duas (decisão A).
    row(rows, Permission.MEMBER_LIST, allow(), allow(), allow(), deny(), deny());
    row(rows, Permission.MEMBER_LIST_COLLABORATORS, allow(), allow(), allow(), allow(), deny());
    // Quem convida vê todos os convites, inclusive os de OWNER, para um ADMIN saber que um endereço
    // já foi convidado; ver não é revogar: um ADMIN continua sem poder revogar um convite de OWNER
    // (GOV-29, decidida em 2026-12-23).
    row(rows, Permission.INVITATION_LIST, allow(), allow(), deny(), deny(), deny());
    row(
        rows,
        Permission.INVITATION_CREATE,
        allow(),
        allowIf(GRANTED_ROLE_IS_NOT_OWNER),
        deny(),
        deny(),
        deny());
    row(
        rows,
        Permission.INVITATION_REVOKE,
        allow(),
        allowIf(GRANTED_ROLE_IS_NOT_OWNER),
        deny(),
        deny(),
        deny());
    row(
        rows,
        Permission.MEMBER_CHANGE_ROLE,
        allow(),
        allowIf(TARGET_IS_NOT_OWNER, GRANTED_ROLE_IS_NOT_OWNER),
        deny(),
        deny(),
        deny());
    row(
        rows,
        Permission.MEMBER_REMOVE,
        allow(),
        allowIf(TARGET_IS_NOT_OWNER),
        deny(),
        deny(),
        deny());

    // Projetos (N4): OWNER e ADMIN em todos os projetos; MANAGER, MEMBER e VIEWER só naqueles de
    // que participam; dos três, só o MANAGER pode alterar um.
    row(rows, Permission.PROJECT_CREATE, allow(), allow(), allow(), deny(), deny());
    row(
        rows,
        Permission.PROJECT_READ,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT));
    row(
        rows,
        Permission.PROJECT_UPDATE,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.PROJECT_ARCHIVE,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.PROJECT_MANAGE_MEMBERS,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.PROJECT_READ_HISTORY,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());

    // Tarefas (N4, N5, N6). Um MEMBER só muda a situação, que é o progresso, das tarefas de que é
    // responsável, e não cria nenhuma (Q3). Um VIEWER nunca escreve e nunca tem uma tarefa.
    row(
        rows,
        Permission.TASK_READ,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT));
    row(
        rows,
        Permission.TASK_CREATE,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.TASK_UPDATE,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.TASK_ASSIGN,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        deny(),
        deny());
    row(
        rows,
        Permission.TASK_UPDATE_PROGRESS,
        allow(),
        allow(),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT, RESPONSIBLE_FOR_TASK),
        deny());
    // Todo papel, menos VIEWER, pode ser responsável por uma tarefa de um projeto de que participa;
    // até um OWNER precisa participar, já que o responsável é um participante do projeto
    // (tasks_assignee_fkey).
    row(
        rows,
        Permission.TASK_HOLD_ASSIGNMENT,
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        allowIf(ASSIGNED_TO_PROJECT),
        deny());

    return new RolePermissionMatrix(rows);
  }

  private static void row(
      Map<Permission, Map<TenantRole, Rule>> rows,
      Permission permission,
      Rule owner,
      Rule admin,
      Rule manager,
      Rule member,
      Rule viewer) {
    Map<TenantRole, Rule> row = new EnumMap<>(TenantRole.class);
    row.put(TenantRole.OWNER, owner);
    row.put(TenantRole.ADMIN, admin);
    row.put(TenantRole.MANAGER, manager);
    row.put(TenantRole.MEMBER, member);
    row.put(TenantRole.VIEWER, viewer);
    if (rows.put(permission, Collections.unmodifiableMap(row)) != null) {
      throw new IllegalStateException("Permission defined twice in the matrix: " + permission);
    }
  }
}
