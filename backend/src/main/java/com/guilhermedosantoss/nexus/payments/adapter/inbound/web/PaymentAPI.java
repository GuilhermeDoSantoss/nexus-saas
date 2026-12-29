package com.guilhermedosantoss.nexus.payments.adapter.inbound.web;

import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ProblemResponse;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

/**
 * Payments of an organization, browser API ({@code PAY-03}, ADR-007). Session required, and only an
 * OWNER: every other role answers {@code 403 authorization.permission_denied} on both routes.
 *
 * <p><b>Start a purchase</b>: {@code POST .../payments} with {@code {"plan": "PRO", "method":
 * "PIX"}}, the CSRF token and an {@code Idempotency-Key}. The price, the currency and the period
 * come from the catalog. The answer is a payment, new or the one that already existed ({@code
 * CreatePaymentUseCase} says when), with a {@code Location}:
 *
 * <ul>
 *   <li>{@code 201} when what happened is known: the Pix can be paid, or the charge was refused or
 *       canceled, which is a result of the purchase and not a failure of the request;
 *   <li>{@code 202} when the provider has not said yet, or its answer was lost: {@code CREATED} or
 *       {@code PROCESSING}. The client reads the payment again later and <strong>never starts
 *       another purchase to find out</strong>;
 *   <li>{@code 400 provisioning.invalid_idempotency_key}, {@code payment.invalid_plan}, {@code
 *       payment.invalid_method}, {@code payment.unexpected_field} (see {@link
 *       CreatePaymentRequest}) or {@code request.validation_failed};
 *   <li>{@code 409 payment.idempotency_key_reused}, {@code payment.in_progress} or {@code
 *       payment.plan_already_in_force}; nothing was charged by this request;
 *   <li>{@code 429 request.rate_limited}: a person starts few purchases, and a program that tests
 *       stolen cards starts many;
 *   <li>{@code 503 payment.purchases_unavailable} where there is no provider; {@code 503
 *       payment.result_not_stored} when the charge was asked for and its result was lost here.
 * </ul>
 *
 * <p><b>Read</b>: {@code GET .../payments/{paymentId}}: {@code 200} with the payment as stored now,
 * including the code of a Pix without an outcome. The client compares {@code expiresAt} with the
 * clock: a Pix past it can no longer be paid, and stays {@code AWAITING_PAYMENT} until the platform
 * hears from the provider what became of it. {@code 404 payment.not_found} when it does not exist
 * or belongs to another organization, the same in both cases.
 *
 * <p>No route confirms a payment or activates a plan, and none will: that follows only from asking
 * the provider.
 */
public interface PaymentAPI {

  String PAYMENTS_PATH = "/app/api/v1/organizations/{tenantId}/payments";

  String PAYMENT_PATH = PAYMENTS_PATH + "/{paymentId}";

  String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

  @Tag(name = "Pagamentos")
  @Operation(
      operationId = "createPayment",
      summary = "Iniciar a contratação do PRO",
      description =
          "Somente OWNER. O preço, a moeda e o período vêm do catálogo; um valor enviado é"
              + " ignorado. Idempotente pela `Idempotency-Key`. Com uma cobrança em aberto do mesmo"
              + " método, devolve essa cobrança. Com um Pix à espera de pagamento e outro método,"
              + " desiste do Pix e cria a nova. Não ativa o plano: isso depende da confirmação do"
              + " provedor.")
  @ApiResponse(
      responseCode = "201",
      description =
          "A situação é conhecida: Pix à espera de pagamento ou cobrança encerrada (`status` diz como)",
      headers =
          @Header(
              name = "Location",
              description = "URL do recurso criado",
              schema = @Schema(type = "string")),
      content =
          @Content(
              schema = @Schema(implementation = PaymentResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "5f2d7c1e-8a4b-4c3d-9e6f-1a2b3c4d5e6f", "plan": "PRO", "method": "PIX", "status": "AWAITING_PAYMENT", "amountCents": 4990, "currency": "BRL", "periodDays": 30, "pixCode": "codigo-pix-copia-e-cola", "expiresAt": "2026-12-29T15:00:00Z", "confirmedAt": null, "createdAt": "2026-12-29T14:30:00Z"}
                          """)))
  @ApiResponse(
      responseCode = "202",
      description =
          "O provedor ainda não disse o resultado. Leia o pagamento depois; não inicie outra"
              + " contratação para descobrir",
      headers =
          @Header(
              name = "Location",
              description = "URL do recurso criado",
              schema = @Schema(type = "string")),
      content =
          @Content(
              schema = @Schema(implementation = PaymentResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "5f2d7c1e-8a4b-4c3d-9e6f-1a2b3c4d5e6f", "plan": "PRO", "method": "CREDIT_CARD", "status": "PROCESSING", "amountCents": 4990, "currency": "BRL", "periodDays": 30, "pixCode": null, "expiresAt": null, "confirmedAt": null, "createdAt": "2026-12-29T14:30:00Z"}
                          """)))
  @ProblemResponse(
      status = 400,
      codes = {
        "provisioning.invalid_idempotency_key",
        "payment.invalid_plan",
        "payment.invalid_method",
        "payment.unexpected_field"
      })
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(
      status = 409,
      codes = {
        "payment.idempotency_key_reused",
        "payment.in_progress",
        "payment.plan_already_in_force"
      })
  @ProblemResponse(
      status = 503,
      codes = {"payment.purchases_unavailable", "payment.result_not_stored"})
  @PostMapping(
      path = PAYMENTS_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  ResponseEntity<PaymentResponse> create(
      TenantAccess access,
      @Parameter(
              description =
                  "UUID gerado pelo cliente por intenção de compra; a repetição com a mesma chave e o mesmo corpo devolve o mesmo pagamento e não cobra de novo.")
          @RequestHeader(IDEMPOTENCY_KEY_HEADER)
          String idempotencyKey,
      @Valid @RequestBody CreatePaymentRequest request);

  @Tag(name = "Pagamentos")
  @Operation(
      operationId = "getPayment",
      summary = "Ler pagamento",
      description =
          "Somente OWNER. O pagamento como está gravado, com o código de um Pix ainda sem desfecho."
              + " Compare `expiresAt` com o relógio: passado o prazo, o código não pode mais ser"
              + " pago, embora o pagamento continue `AWAITING_PAYMENT` até o provedor informar o"
              + " que houve. Um pagamento inexistente ou de outra organização responde o mesmo"
              + " `404 payment.not_found`.")
  @ApiResponse(
      responseCode = "200",
      description = "O pagamento",
      content =
          @Content(
              schema = @Schema(implementation = PaymentResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"id": "5f2d7c1e-8a4b-4c3d-9e6f-1a2b3c4d5e6f", "plan": "PRO", "method": "PIX", "status": "AWAITING_PAYMENT", "amountCents": 4990, "currency": "BRL", "periodDays": 30, "pixCode": "codigo-pix-copia-e-cola", "expiresAt": "2026-12-29T15:00:00Z", "confirmedAt": null, "createdAt": "2026-12-29T14:30:00Z"}
                          """)))
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 404, codes = "payment.not_found")
  @GetMapping(path = PAYMENT_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  PaymentResponse get(TenantAccess access, @PathVariable("paymentId") String paymentId);
}
