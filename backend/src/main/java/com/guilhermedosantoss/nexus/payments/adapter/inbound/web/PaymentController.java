package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.payments.application.dto.CreatePaymentCommand;
import com.guilhermedosantoss.nexus.payments.application.dto.GetPaymentQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.ListPaymentsQuery;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentCursor;
import com.guilhermedosantoss.nexus.payments.application.dto.PaymentDetails;
import com.guilhermedosantoss.nexus.payments.application.usecase.CreatePaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.GetPaymentUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.ListPaymentOptionsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.ListPaymentsUseCase;
import com.guilhermedosantoss.nexus.payments.application.usecase.OpenCardAuthenticationUseCase;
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
 * Controller fino da {@link PaymentAPI}: converte, delega, traduz. Autorização, preço, idempotência
 * e a chamada ao provedor são dos casos de uso.
 *
 * <p>O status da resposta fala do resultado, e não de o pagamento ser novo: um cliente que repete
 * uma requisição porque perdeu a resposta precisa ouvir o mesmo que teria ouvido na primeira vez.
 */
@RestController
class PaymentController implements PaymentAPI {

  private final CreatePaymentUseCase create;
  private final GetPaymentUseCase get;
  private final ListPaymentsUseCase list;
  private final ListPaymentOptionsUseCase options;
  private final OpenCardAuthenticationUseCase openAuthentication;

  PaymentController(
      CreatePaymentUseCase create,
      GetPaymentUseCase get,
      ListPaymentsUseCase list,
      ListPaymentOptionsUseCase options,
      OpenCardAuthenticationUseCase openAuthentication) {
    this.create = Objects.requireNonNull(create, "create");
    this.get = Objects.requireNonNull(get, "get");
    this.list = Objects.requireNonNull(list, "list");
    this.options = Objects.requireNonNull(options, "options");
    this.openAuthentication = Objects.requireNonNull(openAuthentication, "openAuthentication");
  }

  @Override
  public ResponseEntity<PaymentResponse> create(
      TenantAccess access, String idempotencyKey, CreatePaymentRequest request) {
    request.requireOnlyKnownFields();
    PaymentDetails payment =
        create.execute(
            new CreatePaymentCommand(
                access,
                idempotencyKey,
                request.paidPlan(),
                request.paymentMethod(),
                request.payer()));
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
  public PaymentOptionsResponse options(TenantAccess access) {
    return PaymentOptionsResponse.of(options.execute(access));
  }

  @Override
  public CardAuthenticationResponse openCardAuthentication(TenantAccess access) {
    return CardAuthenticationResponse.of(openAuthentication.execute(access));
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
