package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.usecase.CreatePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.GetPaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.PaymentNotFoundException;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentId;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.net.URI;
import java.util.Objects;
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

  PaymentController(CreatePaymentUseCase create, GetPaymentUseCase get) {
    this.create = Objects.requireNonNull(create, "create");
    this.get = Objects.requireNonNull(get, "get");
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
  public PaymentResponse get(TenantAccess access, String paymentId) {
    return PaymentResponse.of(
        get.execute(
            new GetPaymentQuery(
                access, PaymentId.parse(paymentId).orElseThrow(PaymentNotFoundException::new))));
  }
}
