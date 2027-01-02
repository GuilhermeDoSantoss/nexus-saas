package com.guilhermedosantoss.nexus.projects.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.projects.application.dto.GetOrganizationSummaryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.OrganizationSummary;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.dto.WorkIndicators;
import com.guilhermedosantoss.nexus.projects.application.port.WorkIndicatorQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionGuard;
import com.guilhermedosantoss.nexus.shared.domain.authorization.AuthorizationDecision;
import com.guilhermedosantoss.nexus.shared.domain.authorization.Permission;
import com.guilhermedosantoss.nexus.shared.domain.authorization.ResourceFacts;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * O resumo de uma organização com a matriz de permissões real e substitutos que registram no lugar
 * das consultas: o alcance que cada papel recebe, tudo lido numa transação só de leitura, quem lê e
 * o dia repassados sem mudança, e nada contado quando a matriz recusa. O SQL está provado no
 * PostgreSQL em {@code OrganizationSummaryIntegrationTest}.
 */
class DefaultGetOrganizationSummaryUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId CALLER = new IdentityId(UUID.randomUUID());
  private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);
  private static final WorkIndicators WORK = new WorkIndicators(1, 2, 3, 4, 5, 6, 7, 8);

  private final List<String> calls = new ArrayList<>();
  private final PermissionGuard matrix =
      new DefaultPermissionGuard(RolePermissionMatrix.standard());

  private final WorkIndicatorQueries queries =
      (tenantId, reader, scope, today) -> {
        assertThat(tenantId).isEqualTo(TENANT);
        assertThat(reader).isEqualTo(CALLER);
        calls.add("indicators " + scope + " " + today);
        return WORK;
      };

  private final TenantTransactionRunner runner =
      new TenantTransactionRunner() {
        @Override
        public <T> T execute(TenantContext context, Supplier<T> work) {
          throw new AssertionError("the summary must run in a read-only transaction");
        }

        @Override
        public <T> T read(TenantContext context, Supplier<T> work) {
          calls.add("begin");
          T result = work.get();
          calls.add("end");
          return result;
        }
      };

  @ParameterizedTest
  @CsvSource({
    "OWNER, ORGANIZATION",
    "ADMIN, ORGANIZATION",
    "MANAGER, ASSIGNED",
    "MEMBER, ASSIGNED",
    "VIEWER, ASSIGNED"
  })
  void eachRoleGetsTheScopeOfTheProjectListInOneTransaction(
      TenantRole role, ProjectReadScope scope) {
    OrganizationSummary summary = summary(matrix, role);

    assertThat(summary).isEqualTo(new OrganizationSummary(scope, WORK, OptionalLong.of(9)));
    assertThat(calls)
        .containsExactly("begin", "indicators " + scope + " 2026-12-28", "members", "end");
  }

  /**
   * A contagem de membros é decisão de {@code organizations}: uma resposta vazia passa como está.
   */
  @Test
  void anUnknownNumberOfMembersIsNeverTurnedIntoZero() {
    OrganizationSummary summary =
        new DefaultGetOrganizationSummaryUseCase(
                matrix, runner, queries, access -> OptionalLong.empty())
            .execute(new GetOrganizationSummaryQuery(access(TenantRole.VIEWER), TODAY));

    assertThat(summary.activeMembers()).isEmpty();
  }

  /**
   * Se a matriz um dia deixasse de dar os projetos a um papel, ou desse os projetos sem as tarefas
   * deles, o resumo recusa antes de qualquer comando, em vez de dizer quanto trabalho existe.
   */
  @ParameterizedTest
  @EnumSource(
      value = Permission.class,
      names = {"PROJECT_READ", "TASK_READ"})
  void aRoleWithoutOneOfTheTwoReadingsGetsNothing(Permission withheld) {
    PermissionGuard narrower = withholding(withheld);

    for (TenantRole role : TenantRole.values()) {
      assertThatThrownBy(() -> summary(narrower, role))
          .as(role.name())
          .isInstanceOf(PermissionDeniedException.class);
    }
    assertThat(calls).isEmpty();
  }

  private OrganizationSummary summary(PermissionGuard guard, TenantRole role) {
    return new DefaultGetOrganizationSummaryUseCase(
            guard,
            runner,
            queries,
            access -> {
              calls.add("members");
              return OptionalLong.of(9);
            })
        .execute(new GetOrganizationSummaryQuery(access(role), TODAY));
  }

  // A matriz real, com a diferença de que uma permissão é recusada a todos.
  private PermissionGuard withholding(Permission withheld) {
    return new PermissionGuard() {
      @Override
      public AuthorizationDecision decide(
          TenantAccess access, Permission permission, ResourceFacts facts) {
        return permission == withheld
            ? AuthorizationDecision.DENIED_FOR_ROLE
            : matrix.decide(access, permission, facts);
      }

      @Override
      public AuthorizationDecision decideForRole(
          TenantRole role, Permission permission, ResourceFacts facts) {
        throw new AssertionError("not used");
      }
    };
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(new TenantContext(TENANT, CALLER), role);
  }
}
