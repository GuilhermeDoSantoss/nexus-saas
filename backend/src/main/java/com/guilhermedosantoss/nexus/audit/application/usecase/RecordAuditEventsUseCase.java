package com.guilhermedosantoss.nexus.audit.application.usecase;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditRecords;
import com.guilhermedosantoss.nexus.shared.application.usecase.UnitUseCase;

/**
 * Registra uma ação sobre vários recursos como um evento por recurso, gravados por um comando só
 * ({@code AUD-01}, {@code GOV-33}).
 *
 * <p>O contrato é o de {@link RecordAuditEventUseCase}: chamado dentro da transação de tenant da
 * mudança que registra, como a última escrita dela, para os eventos serem confirmados ou desfeitos
 * com ela; fora dessa transação, falha antes de gravar. Um lote vazio não grava nada. Todo evento é
 * validado como um isolado seria, antes de qualquer gravação.
 */
public interface RecordAuditEventsUseCase extends UnitUseCase<AuditRecords> {}
