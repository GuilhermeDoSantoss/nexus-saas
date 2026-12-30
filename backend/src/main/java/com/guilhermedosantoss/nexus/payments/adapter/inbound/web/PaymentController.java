package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.ListPaymentsQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.usecase.CreatePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.GetPaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.ListPaymentsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.PaymentNotFoundException;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.net.URI;
import java.util.Objects;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin controller of {@link PaymentAPI}: converts, delegates, translates. Authorization, price,
 * idempotency and the call to the provider are the use cases'.
 *
 * <p>The status of the answer is about the result, not about whether the payment is new: a client
 * that repeats a request because it lost the answer must be told the same thing that it would have
 * been told the first time.
 */
@RestController
class PaymentController implements PaymentAPI {

  private final CreatePaymentUseCase create;
  private final GetPaymentUseCase get;
  private final ListPaymentsUseCase list;

  PaymentController(CreatePaymentUseCase create, GetPaymentUseCase get, ListPaymentsUseCase list) {
    this.create = Objects.requireNonNull(create, "create");
    this.get = Objects.requireNonNull(get, "get");
    this.list = Objects.requireNonNull(list, "list");
  }

  @Override
  public ResponseEntity<PaymentResponse> create(
      TenantAccess access, String idempotencyKey, CreatePaymentRequest request) {
    request.requireOnlyKnownFields();
    PaymentDetails payment =
        create.execute(
            new CreatePaymentCommand(
                access, idempotencyKey, request.paidPlan(), request.paymentMethod()));
    URI location =
        URI.create(
            PAYMENT_PATH
                .replace("{tenantId}", access.context().tenantId().toString())
                .replace("{paymentId}", payment.id().toString()));
    return ResponseEntity.status(payment.resultPending() ? HttpStatus.ACCEPTED : HttpStatus.CREATED)
        .location(location)
        .body(PaymentResponse.of(payment));
  }

  @Override
  public PaymentPageResponse list(TenantAccess access, int limit, String cursor) {
    TenantId tenantId = access.context().tenantId();
    Optional<PaymentCursor> after =
        cursor == null
            ? Optional.empty()
            : Optional.of(PaymentCursorCodec.decode(cursor, tenantId));
    return PaymentPageResponse.of(
        list.execute(new ListPaymentsQuery(access, new PageRequest<>(after, limit))), tenantId);
  }

  @Override
  public PaymentResponse get(TenantAccess access, String paymentId) {
    return PaymentResponse.of(
        get.execute(
            new GetPaymentQuery(
                access, PaymentId.parse(paymentId).orElseThrow(PaymentNotFoundException::new))));
  }
}
