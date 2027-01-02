package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.PaymentHistoryEntry;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Uma página do histórico de pagamentos, os mais novos primeiro, e o cursor da próxima, ou {@code
 * null} na última ({@code PAY-10}).
 */
public record PaymentPageResponse(List<PaymentHistoryEntryResponse> items, String nextCursor) {

  static PaymentPageResponse of(KeysetSlice<PaymentHistoryEntry> page, TenantId tenantId) {
    return new PaymentPageResponse(
        page.items().stream().map(PaymentHistoryEntryResponse::of).toList(),
        page.continueAfter(PaymentHistoryEntry::position)
            .map(position -> PaymentCursorCodec.encode(position, tenantId))
            .orElse(null));
  }
}
