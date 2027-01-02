package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecord;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Registra um evento de negócio na trilha de auditoria da organização da operação ({@code AUD-01}).
 *
 * <p>Tem de ser chamado dentro da transação de tenant da mudança que registra, como a última
 * escrita dela: o evento é confirmado junto com a mudança ou desfeito com ela. Chamado sem essa
 * transação, falha antes de gravar qualquer coisa.
 */
public interface RecordAuditEventUseCase extends UnitUseCase<AuditRecord> {}
