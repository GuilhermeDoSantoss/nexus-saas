package com.guilhermedosantoss.nexus.access.domain.authorization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Toda célula da matriz de permissões contra uma expectativa escrita sem depender dela ({@code
 * ACC-01}).
 *
 * <p>A tabela esperada abaixo foi transcrita à mão da matriz de acesso do produto ({@code
 * docs/product/ACCESS_CONTROL_MATRIX.md}), das decisões {@code GOV-16} e {@code GOV-25} e da
 * restrição de VIEWER de {@code TSK-03}; não é lida da implementação. Cada célula é um código:
 *
 * <ul>
 *   <li>{@code Y}, permitida em qualquer recurso; {@code -}, negada ao papel;
 *   <li>{@code P}, permitida só num projeto de que o membro participa (N4);
 *   <li>{@code PR}, permitida só numa tarefa de um projeto de que o membro participa e pela qual é
 *       responsável (N5);
 *   <li>{@code G}, permitida só se o papel concedido não é OWNER (N1, o limite de um ADMIN);
 *   <li>{@code T}, permitida só se o membro alcançado não é um OWNER (N2);
 *   <li>{@code TG}, as duas condições acima (N2).
 * </ul>
 *
 * <p>Para cada uma das 120 células são feitas três perguntas: sem fato nenhum, com fatos que
 * satisfazem todas as condições do código, e com fatos que quebram uma condição de cada vez. Uma
 * célula transcrita de forma diferente da implementação falha em pelo menos uma delas.
 */
class RolePermissionMatrixTest {

  //                          OWNER ADMIN MANAGER MEMBER VIEWER
  private static final String EXPECTED =
      """
      ORGANIZATION_READ             Y   Y   Y   Y   Y
      ORGANIZATION_UPDATE_SETTINGS  Y   -   -   -   -
      PLAN_READ_USAGE               Y   Y   Y   Y   Y
      PLAN_SUBSCRIBE                Y   -   -   -   -
      PAYMENT_READ                  Y   -   -   -   -
      AUDIT_READ                    Y   Y   -   -   -
      MEMBER_LIST                   Y   Y   Y   -   -
      MEMBER_LIST_COLLABORATORS     Y   Y   Y   Y   -
      INVITATION_LIST               Y   Y   -   -   -
      INVITATION_CREATE             Y   G   -   -   -
      INVITATION_REVOKE             Y   G   -   -   -
      MEMBER_CHANGE_ROLE            Y   TG  -   -   -
      MEMBER_REMOVE                 Y   T   -   -   -
      PROJECT_CREATE                Y   Y   Y   -   -
      PROJECT_READ                  Y   Y   P   P   P
      PROJECT_UPDATE                Y   Y   P   -   -
      PROJECT_ARCHIVE               Y   Y   P   -   -
      PROJECT_MANAGE_MEMBERS        Y   Y   P   -   -
      PROJECT_READ_HISTORY          Y   Y   P   -   -
      TASK_READ                     Y   Y   P   P   P
      TASK_CREATE                   Y   Y   P   -   -
      TASK_UPDATE                   Y   Y   P   -   -
      TASK_ASSIGN                   Y   Y   P   -   -
      TASK_UPDATE_PROGRESS          Y   Y   P   PR  -
      TASK_HOLD_ASSIGNMENT          P   P   P   P   -
      """;

  private static final List<TenantRole> COLUMNS =
      List.of(
          TenantRole.OWNER,
          TenantRole.ADMIN,
          TenantRole.MANAGER,
          TenantRole.MEMBER,
          TenantRole.VIEWER);

  private final RolePermissionMatrix matrix = RolePermissionMatrix.standard();

  /** Um caso por célula da tabela esperada. */
  static Stream<Arguments> cells() {
    List<Arguments> cells = new ArrayList<>();
    expected()
        .forEach((permission, row) ->
            row.forEach((role, code) -> cells.add(Arguments.of(permission, role, code))));
    return cells.stream();
  }

  // ------------------------------------------------------------------------------ todas as células

  @ParameterizedTest(name = "{0} / {1} = {2}")
  @MethodSource("cells")
  void withoutFactsOnlyUnconditionalCellsAllow(
      Permission permission, TenantRole role, String code) {
    AuthorizationDecision expected =
        switch (code) {
          case "Y" -> AuthorizationDecision.ALLOWED;
          case "-" -> AuthorizationDecision.DENIED_FOR_ROLE;
          default -> AuthorizationDecision.DENIED_FOR_RESOURCE;
        };

    assertThat(matrix.decide(role, permission, ResourceFacts.none())).isEqualTo(expected);
  }

  @ParameterizedTest(name = "{0} / {1} = {2}")
  @MethodSource("cells")
  void factsThatSatisfyTheConditionsAllowEveryGrantedCell(
      Permission permission, TenantRole role, String code) {
    AuthorizationDecision expected =
        code.equals("-") ? AuthorizationDecision.DENIED_FOR_ROLE : AuthorizationDecision.ALLOWED;

    assertThat(matrix.decide(role, permission, satisfying(code))).isEqualTo(expected);
  }

  @ParameterizedTest(name = "{0} / {1} = {2}")
  @MethodSource("cells")
  void breakingAnyConditionDeniesTheConditionalCells(
      Permission permission, TenantRole role, String code) {
    for (ResourceFacts broken : breaking(code)) {
      assertThat(matrix.decide(role, permission, broken))
          .as("%s / %s with %s", permission, role, broken)
          .isEqualTo(AuthorizationDecision.DENIED_FOR_RESOURCE);
    }
  }

  // ------------------------------------------------------------------------------------ completude

  /** Uma permissão ou um papel acrescentado depois sem uma expectativa falha primeiro aqui. */
  @Test
  void theExpectedTableCoversEveryPermissionAndEveryRole() {
    assertThat(expected().keySet()).containsExactlyInAnyOrder(Permission.values());
    expected()
        .values()
        .forEach(row -> assertThat(row.keySet()).containsExactlyInAnyOrder(TenantRole.values()));
  }

  /**
   * Uma matriz que esquece uma permissão, um papel numa linha ou a regra de uma célula não pode ser
   * montada.
   */
  @Test
  void anIncompleteMatrixCannotBeBuilt() {
    Map<Permission, Map<TenantRole, Rule>> missingRow = completeTable();
    missingRow.remove(Permission.TASK_UPDATE_PROGRESS);
    assertThatThrownBy(() -> new RolePermissionMatrix(missingRow))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("TASK_UPDATE_PROGRESS");

    Map<Permission, Map<TenantRole, Rule>> missingRole = completeTable();
    missingRole.get(Permission.AUDIT_READ).remove(TenantRole.VIEWER);
    assertThatThrownBy(() -> new RolePermissionMatrix(missingRole))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("VIEWER");

    Map<Permission, Map<TenantRole, Rule>> emptyCell = completeTable();
    emptyCell.get(Permission.PLAN_SUBSCRIBE).put(TenantRole.ADMIN, null);
    assertThatThrownBy(() -> new RolePermissionMatrix(emptyCell))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("ADMIN");
  }

  // ----------------------------------------------------------------------------- cenários nomeados

  @Test
  void anAdminCannotSubscribeToAPlanNorReadPayments() {
    assertDenied(TenantRole.ADMIN, Permission.PLAN_SUBSCRIBE, ResourceFacts.none());
    assertDenied(TenantRole.ADMIN, Permission.PAYMENT_READ, ResourceFacts.none());
    assertAllowed(TenantRole.OWNER, Permission.PLAN_SUBSCRIBE, ResourceFacts.none());
  }

  @Test
  void anAdminNeverActsOnAnOwnerNorGrantsOwner() {
    assertThat(
            decide(
                TenantRole.ADMIN, Permission.MEMBER_REMOVE, ResourceFacts.member(TenantRole.OWNER)))
        .isEqualTo(AuthorizationDecision.DENIED_FOR_RESOURCE);
    assertThat(
            decide(
                TenantRole.ADMIN,
                Permission.MEMBER_CHANGE_ROLE,
                ResourceFacts.roleChange(TenantRole.OWNER, TenantRole.VIEWER)))
        .isEqualTo(AuthorizationDecision.DENIED_FOR_RESOURCE);
    assertThat(
            decide(
                TenantRole.ADMIN,
                Permission.INVITATION_CREATE,
                ResourceFacts.invitation(TenantRole.OWNER)))
        .isEqualTo(AuthorizationDecision.DENIED_FOR_RESOURCE);
    // O limite exato (GOV-16): outro ADMIN é um membro que o ADMIN pode alcançar.
    assertAllowed(
        TenantRole.ADMIN,
        Permission.MEMBER_CHANGE_ROLE,
        ResourceFacts.roleChange(TenantRole.ADMIN, TenantRole.MEMBER));
    assertAllowed(
        TenantRole.ADMIN, Permission.MEMBER_REMOVE, ResourceFacts.member(TenantRole.ADMIN));
  }

  /**
   * Elevar o próprio papel a OWNER é conceder OWNER, negado a um ADMIN como qualquer outra
   * concessão dessas.
   */
  @Test
  void anAdminCannotRaiseItsOwnRoleToOwner() {
    assertThat(
            decide(
                TenantRole.ADMIN,
                Permission.MEMBER_CHANGE_ROLE,
                ResourceFacts.roleChange(TenantRole.ADMIN, TenantRole.OWNER)))
        .isEqualTo(AuthorizationDecision.DENIED_FOR_RESOURCE);
  }

  /** Papéis sem administração de membros não mudam papel nenhum, nem o próprio. */
  @Test
  void rolesWithoutMemberAdministrationChangeNoRole() {
    for (TenantRole role : List.of(TenantRole.MANAGER, TenantRole.MEMBER, TenantRole.VIEWER)) {
      assertThat(
              decide(
                  role,
                  Permission.MEMBER_CHANGE_ROLE,
                  ResourceFacts.roleChange(role, TenantRole.ADMIN)))
          .as(role.name())
          .isEqualTo(AuthorizationDecision.DENIED_FOR_ROLE);
    }
  }

  /**
   * Uma organização pode ter vários OWNERs (GOV-25, decisão C): só um OWNER promove a OWNER, e a
   * matriz o deixa agir sobre outro OWNER. Manter pelo menos um OWNER é o invariante do caso de uso
   * que muda memberships, e não uma célula.
   */
  @Test
  void onlyAnOwnerGrantsOwner() {
    assertAllowed(
        TenantRole.OWNER,
        Permission.MEMBER_CHANGE_ROLE,
        ResourceFacts.roleChange(TenantRole.ADMIN, TenantRole.OWNER));
    assertAllowed(
        TenantRole.OWNER, Permission.INVITATION_CREATE, ResourceFacts.invitation(TenantRole.OWNER));
    for (TenantRole role :
        List.of(TenantRole.ADMIN, TenantRole.MANAGER, TenantRole.MEMBER, TenantRole.VIEWER)) {
      // O ADMIN é recusado pela condição da célula dele; os outros, pelo próprio papel.
      assertThat(
              decide(
                      role,
                      Permission.MEMBER_CHANGE_ROLE,
                      ResourceFacts.roleChange(TenantRole.ADMIN, TenantRole.OWNER))
                  .allowed())
          .as("%s promotes to OWNER", role)
          .isFalse();
      assertThat(
              decide(role, Permission.INVITATION_CREATE, ResourceFacts.invitation(TenantRole.OWNER))
                  .allowed())
          .as("%s invites an OWNER", role)
          .isFalse();
    }
    assertAllowed(
        TenantRole.OWNER,
        Permission.MEMBER_CHANGE_ROLE,
        ResourceFacts.roleChange(TenantRole.OWNER, TenantRole.ADMIN));
    assertAllowed(
        TenantRole.OWNER, Permission.MEMBER_REMOVE, ResourceFacts.member(TenantRole.OWNER));
  }

  /**
   * Listar membros não é administrá-los (GOV-25, decisão A): o MANAGER os lista com papéis e
   * situação, o MEMBER só vê a visão de colaboração, o VIEWER não vê nenhuma das duas, e nenhum dos
   * três pode mudar uma membership.
   */
  @Test
  void listingMembersGrantsNoAdministration() {
    assertAllowed(TenantRole.MANAGER, Permission.MEMBER_LIST, ResourceFacts.none());
    assertAllowed(TenantRole.MEMBER, Permission.MEMBER_LIST_COLLABORATORS, ResourceFacts.none());
    assertThat(decide(TenantRole.MEMBER, Permission.MEMBER_LIST, ResourceFacts.none()))
        .isEqualTo(AuthorizationDecision.DENIED_FOR_ROLE);
    for (Permission listing :
        List.of(Permission.MEMBER_LIST, Permission.MEMBER_LIST_COLLABORATORS)) {
      assertThat(decide(TenantRole.VIEWER, listing, ResourceFacts.none()))
          .isEqualTo(AuthorizationDecision.DENIED_FOR_ROLE);
    }
    for (TenantRole role : List.of(TenantRole.MANAGER, TenantRole.MEMBER)) {
      for (Permission administration :
          List.of(
              Permission.MEMBER_CHANGE_ROLE,
              Permission.MEMBER_REMOVE,
              Permission.INVITATION_CREATE,
              Permission.INVITATION_REVOKE)) {
        assertThat(
                decide(
                    role,
                    administration,
                    ResourceFacts.roleChange(TenantRole.VIEWER, TenantRole.VIEWER)))
            .as(role + " " + administration)
            .isEqualTo(AuthorizationDecision.DENIED_FOR_ROLE);
      }
    }
  }

  /**
   * As informações operacionais do plano são lidas por todo membro (decisão B); contratar o plano e
   * ler pagamentos ficam com o OWNER (decisão E).
   */
  @Test
  void everyMemberReadsThePlanButOnlyTheOwnerTouchesMoney() {
    for (TenantRole role : TenantRole.values()) {
      assertAllowed(role, Permission.PLAN_READ_USAGE, ResourceFacts.none());
      if (role != TenantRole.OWNER) {
        for (Permission money : List.of(Permission.PLAN_SUBSCRIBE, Permission.PAYMENT_READ)) {
          assertThat(decide(role, money, ResourceFacts.none()))
              .as(role + " " + money)
              .isEqualTo(AuthorizationDecision.DENIED_FOR_ROLE);
        }
      }
    }
  }

  @Test
  void aManagerAdministersNeitherPlansNorMembers() {
    for (Permission permission :
        List.of(
            Permission.PLAN_SUBSCRIBE, Permission.MEMBER_REMOVE, Permission.INVITATION_CREATE)) {
      assertThat(decide(TenantRole.MANAGER, permission, ResourceFacts.member(TenantRole.VIEWER)))
          .as(permission.name())
          .isEqualTo(AuthorizationDecision.DENIED_FOR_ROLE);
    }
  }

  @Test
  void aMemberCreatesNoProjectAndTouchesOnlyTasksItIsResponsibleFor() {
    assertDenied(TenantRole.MEMBER, Permission.PROJECT_CREATE, ResourceFacts.none());
    assertThat(
            decide(
                TenantRole.MEMBER,
                Permission.TASK_UPDATE_PROGRESS,
                ResourceFacts.task(true, false)))
        .as("a task of its project that is not its own")
        .isEqualTo(AuthorizationDecision.DENIED_FOR_RESOURCE);
    assertThat(decide(TenantRole.MEMBER, Permission.PROJECT_READ, ResourceFacts.project(false)))
        .as("a project it is not assigned to")
        .isEqualTo(AuthorizationDecision.DENIED_FOR_RESOURCE);
    assertDenied(TenantRole.MEMBER, Permission.TASK_UPDATE, ResourceFacts.task(true, true));
    assertAllowed(
        TenantRole.MEMBER, Permission.TASK_UPDATE_PROGRESS, ResourceFacts.task(true, true));
  }

  /** Um VIEWER não pode gravar nada, em recurso nenhum, com fato nenhum. */
  @Test
  void aViewerWritesNothing() {
    List<ResourceFacts> everyFact =
        List.of(
            ResourceFacts.none(),
            ResourceFacts.project(true),
            ResourceFacts.task(true, true),
            ResourceFacts.member(TenantRole.VIEWER),
            ResourceFacts.roleChange(TenantRole.VIEWER, TenantRole.VIEWER),
            ResourceFacts.invitation(TenantRole.VIEWER));
    for (Permission permission : Permission.values()) {
      // As leituras concedidas a um VIEWER; todo o resto é escrita e tem de continuar negado.
      if (permission == Permission.PROJECT_READ
          || permission == Permission.TASK_READ
          || permission == Permission.PLAN_READ_USAGE
          || permission == Permission.ORGANIZATION_READ) {
        continue;
      }
      for (ResourceFacts facts : everyFact) {
        assertThat(decide(TenantRole.VIEWER, permission, facts).allowed())
            .as("%s with %s", permission, facts)
            .isFalse();
      }
    }
  }

  /**
   * OWNER e ADMIN leem todo projeto, participem dele ou não; os fatos nunca restringem uma célula
   * sem condição.
   */
  @Test
  void ownerAndAdminAreNotLimitedToAssignedProjects() {
    for (TenantRole role : List.of(TenantRole.OWNER, TenantRole.ADMIN)) {
      assertAllowed(role, Permission.PROJECT_UPDATE, ResourceFacts.project(false));
      assertAllowed(role, Permission.TASK_UPDATE, ResourceFacts.task(false, false));
    }
  }

  @Test
  void aQuestionWithoutRolePermissionOrFactsIsRejected() {
    assertThatNullPointerException()
        .isThrownBy(() -> matrix.decide(null, Permission.TASK_READ, ResourceFacts.none()));
    assertThatNullPointerException()
        .isThrownBy(() -> matrix.decide(TenantRole.OWNER, null, ResourceFacts.none()));
    assertThatNullPointerException()
        .isThrownBy(() -> matrix.decide(TenantRole.OWNER, Permission.TASK_READ, null));
  }

  /**
   * As células são congeladas: as condições de uma regra não podem ser mudadas depois de a matriz
   * ser montada.
   */
  @Test
  void rulesAreImmutable() {
    Rule rule = Rule.allowIf(Condition.ASSIGNED_TO_PROJECT);

    assertThatThrownBy(() -> rule.conditions().add(Condition.TARGET_IS_NOT_OWNER))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(RolePermissionMatrix.standard()).isSameAs(RolePermissionMatrix.standard());
  }

  // ------------------------------------------------------------------------------------ auxiliares

  private AuthorizationDecision decide(
      TenantRole role, Permission permission, ResourceFacts facts) {
    return matrix.decide(role, permission, facts);
  }

  private void assertAllowed(TenantRole role, Permission permission, ResourceFacts facts) {
    assertThat(decide(role, permission, facts))
        .as("%s %s", role, permission)
        .isEqualTo(AuthorizationDecision.ALLOWED);
  }

  private void assertDenied(TenantRole role, Permission permission, ResourceFacts facts) {
    assertThat(decide(role, permission, facts))
        .as("%s %s", role, permission)
        .isEqualTo(AuthorizationDecision.DENIED_FOR_ROLE);
  }

  /** Fatos com que todas as condições do código valem. */
  private static ResourceFacts satisfying(String code) {
    return switch (code) {
      case "Y", "-" -> ResourceFacts.none();
      case "P" -> ResourceFacts.project(true);
      case "PR" -> ResourceFacts.task(true, true);
      case "G" -> ResourceFacts.invitation(TenantRole.ADMIN);
      case "T" -> ResourceFacts.member(TenantRole.ADMIN);
      case "TG" -> ResourceFacts.roleChange(TenantRole.MANAGER, TenantRole.ADMIN);
      default -> throw new IllegalArgumentException(code);
    };
  }

  /** Fatos que quebram uma condição do código de cada vez; vazio para códigos sem condição. */
  private static List<ResourceFacts> breaking(String code) {
    return switch (code) {
      case "Y", "-" -> List.of();
      case "P" -> List.of(ResourceFacts.project(false), ResourceFacts.member(TenantRole.VIEWER));
      case "PR" -> List.of(ResourceFacts.task(true, false), ResourceFacts.task(false, true));
      case "G" ->
          List.of(
              ResourceFacts.invitation(TenantRole.OWNER), ResourceFacts.member(TenantRole.MEMBER));
      case "T" ->
          List.of(
              ResourceFacts.member(TenantRole.OWNER), ResourceFacts.invitation(TenantRole.MEMBER));
      case "TG" ->
          List.of(
              ResourceFacts.roleChange(TenantRole.OWNER, TenantRole.MEMBER),
              ResourceFacts.roleChange(TenantRole.MEMBER, TenantRole.OWNER),
              ResourceFacts.member(TenantRole.MEMBER),
              ResourceFacts.invitation(TenantRole.MEMBER));
      default -> throw new IllegalArgumentException(code);
    };
  }

  private static Map<Permission, Map<TenantRole, String>> expected() {
    Map<Permission, Map<TenantRole, String>> table = new EnumMap<>(Permission.class);
    for (String line : EXPECTED.strip().split("\n")) {
      String[] cells = line.trim().split("\\s+");
      Map<TenantRole, String> row = new EnumMap<>(TenantRole.class);
      for (int column = 0; column < COLUMNS.size(); column++) {
        row.put(COLUMNS.get(column), cells[column + 1]);
      }
      table.put(Permission.valueOf(cells[0]), row);
    }
    return table;
  }

  private static Map<Permission, Map<TenantRole, Rule>> completeTable() {
    Map<Permission, Map<TenantRole, Rule>> table = new EnumMap<>(Permission.class);
    for (Permission permission : Permission.values()) {
      Map<TenantRole, Rule> row = new EnumMap<>(TenantRole.class);
      for (TenantRole role : TenantRole.values()) {
        row.put(role, Rule.deny());
      }
      table.put(permission, row);
    }
    return table;
  }
}
