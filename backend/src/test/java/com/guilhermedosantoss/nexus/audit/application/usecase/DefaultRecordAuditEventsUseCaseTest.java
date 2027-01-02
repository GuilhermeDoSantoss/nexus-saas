package com.guilhermedosantoss.nexus.audit.application.usecase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.audit.application.port.AuditTrail;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditEvent;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Um lote de registros vira um evento por recurso, cada um validado como um registro sozinho,
 * entregue à trilha numa chamada só ({@code GOV-33}).
 */
class DefaultRecordAuditEventsUseCaseTest {

  private final List<List<AuditEvent>> batches = new ArrayList<>();
  private final RecordAuditEventsUseCase useCase =
      new DefaultRecordAuditEventsUseCase(
          new AuditTrail() {
            @Override
            public void append(AuditEvent event) {
              throw new AssertionError("a batch is never appended one event at a time");
            }

            @Override
            public void appendAll(List<AuditEvent> events) {
              batches.add(events);
            }
          });
  private final TenantContext context =
      new TenantContext(new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID()));

  @Test
  void everyResourceIsOneEventOfTheSameActorAndActionInOneCall() {
    String a = UUID.randomUUID().toString();
    String b = UUID.randomUUID().toString();
    useCase.execute(
        new AuditRecords(context, AuditAction.INVITATION_REVOKED_ON_AUTHORITY_LOSS, List.of(a, b)));

    assertThat(batches).hasSize(1);
    assertThat(batches.getFirst()).extracting(AuditEvent::resourceId).containsExactly(a, b);
    assertThat(batches.getFirst())
        .allSatisfy(event -> {
          assertThat(event.tenantId()).isEqualTo(context.tenantId());
          assertThat(event.actor()).contains(context.identityId());
          assertThat(event.action()).isEqualTo("invitation.revoked_on_authority_loss");
        });
    assertThat(batches.getFirst().get(0).id()).isNotEqualTo(batches.getFirst().get(1).id());
  }

  @Test
  void anEmptyBatchWritesNothing() {
    useCase.execute(new AuditRecords(context, AuditAction.INVITATION_REVOKED, List.of()));

    assertThat(batches).isEmpty();
  }

  /**
   * Um identificador de recurso inválido recusa o lote inteiro antes de qualquer coisa ser gravada.
   */
  @Test
  void anInvalidElementRefusesTheWholeBatch() {
    assertThatThrownBy(() ->
            useCase.execute(
                new AuditRecords(
                    context,
                    AuditAction.INVITATION_REVOKED,
                    List.of(UUID.randomUUID().toString(), "not ok"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThat(batches).isEmpty();
  }
}
