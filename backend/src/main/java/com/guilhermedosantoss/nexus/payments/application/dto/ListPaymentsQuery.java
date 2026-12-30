package com.guilhermedosantoss.nexus.payments.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;

/**
 * A page of the payment history of an organization ({@code PAY-10}).
 *
 * @param access the caller's resolved access; never built from client input
 * @param page the position and size, already bound to this organization by the edge
 */
public record ListPaymentsQuery(TenantAccess access, PageRequest<PaymentCursor> page) {

  public ListPaymentsQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(page, "page");
  }
}
