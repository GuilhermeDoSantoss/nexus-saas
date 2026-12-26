package com.guilhermedosantoss.nexus.audit.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.access.application.usecase.DefaultPermissionGuard;
import com.guilhermedosantoss.nexus.access.domain.authorization.RolePermissionMatrix;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditActorKind;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrailQueries;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionRunner;
import com.guilhermedosantoss.nexus.shared.application.usecase.MemberDisplayNames;
import com.guilhermedosantoss.nexus.shared.application.usecase.PermissionDeniedException;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The audit trail query (AUD-03) against the real matrix with recording stand-ins: MANAGER, MEMBER
 * and VIEWER are refused before any transaction; OWNER and ADMIN get a page in one read-only
 * transaction with exactly two business queries, the page and one batch of names for the distinct
 * authors; an author without a current name keeps an empty name, never an error.
 */
class DefaultListAuditEventsUseCaseTest {

  private static final TenantId TENANT = new TenantId(UUID.randomUUID());
  private static final IdentityId NAMED = new IdentityId(UUID.randomUUID());
  private static final IdentityId DEPARTED = new IdentityId(UUID.randomUUID());
  private static final Instant AT = Instant.parse("2026-12-25T18:00:00Z");

  private final List<String> events = new ArrayList<>();
  private final List<Collection<IdentityId>> nameBatches = new ArrayList<>();
  private List<AuditEntry> stored = List.of();

  private final ListAuditEventsUseCase list =
      new DefaultListAuditEventsUseCase(
          new DefaultPermissionGuard(RolePermissionMatrix.standard()),
          new TenantTransactionRunner() {
            @Override
            public <T> T execute(TenantContext context, Supplier<T> work) {
              throw new AssertionError("Reading the trail never opens a read-write transaction");
            }

            @Override
            public <T> T read(TenantContext context, Supplier<T> work) {
              events.add("read-only transaction");
              return work.get();
            }
          },
          (AuditTrailQueries)
              (tenant, filter, page) -> {
                events.add("page of " + page.rowsToRead());
                return stored;
              },
          (MemberDisplayNames)
              (tenant, identities) -> {
                events.add("one batch of names");
                nameBatches.add(List.copyOf(identities));
                return Map.of(NAMED, "Ana Souza");
              });

  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"MANAGER", "MEMBER", "VIEWER"})
  void rolesThatDoNotReadTheTrailAreRefusedBeforeAnyTransaction(TenantRole role) {
    assertThatThrownBy(() -> list.execute(query(role)))
        .isInstanceOf(PermissionDeniedException.class);
    assertThat(events).isEmpty();
  }

  /**
   * OWNER and ADMIN: one page and one batch of names for the whole page; the named author gets the
   * current name, the departed one an empty name.
   */
  @ParameterizedTest
  @EnumSource(
      value = TenantRole.class,
      names = {"OWNER", "ADMIN"})
  void ownersAndAdminsReadAPageWithOneBatchOfNames(TenantRole role) {
    stored =
        List.of(
            entry(NAMED, "membership.role_changed"),
            entry(NAMED, "project.created"),
            entry(DEPARTED, "task.created"));

    KeysetSlice<AuditEntry> page = list.execute(query(role));

    assertThat(events).containsExactly("read-only transaction", "page of 51", "one batch of names");
    assertThat(page.items())
        .extracting(entry -> entry.actorCurrentName().orElse("-"))
        .containsExactly("Ana Souza", "Ana Souza", "-");
    assertThat(nameBatches.getFirst()).containsOnly(NAMED, DEPARTED);
  }

  /** A full page plus one more row means a next page; the extra row is not shown. */
  @Test
  void oneRowMoreThanThePageMeansThereIsANextPage() {
    stored = List.of(entry(NAMED, "a.b"), entry(NAMED, "a.c"), entry(NAMED, "a.d"));

    KeysetSlice<AuditEntry> page =
        list.execute(
            new ListAuditEventsQuery(
                access(TenantRole.OWNER), AuditFilter.none(), PageRequest.first(2)));

    assertThat(page.items()).hasSize(2);
    assertThat(page.hasNext()).isTrue();
  }

  private static ListAuditEventsQuery query(TenantRole role) {
    return new ListAuditEventsQuery(
        access(role), AuditFilter.none(), new PageRequest<AuditCursor>(Optional.empty(), 50));
  }

  private static TenantAccess access(TenantRole role) {
    return new TenantAccess(new TenantContext(TENANT, new IdentityId(UUID.randomUUID())), role);
  }

  private static AuditEntry entry(IdentityId actor, String action) {
    return new AuditEntry(
        UUID.randomUUID(),
        AT,
        action,
        "resource",
        UUID.randomUUID().toString(),
        AuditActorKind.IDENTITY,
        Optional.of(actor),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }
}
