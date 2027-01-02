package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * Uma página do histórico de pagamentos de uma organização ({@code PAY-10}).
 *
 * @param access o acesso já resolvido de quem chama; nunca é montado a partir do que o cliente
 *     envia
 * @param page a posição e o tamanho, já presos a esta organização pela borda
 */
public record ListPaymentsQuery(TenantAccess access, PageRequest<PaymentCursor> page) {

  public ListPaymentsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}
