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
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Pagamentos de uma organização, API do navegador ({@code PAY-03}, ADR-007). Exige sessão, e só um
 * OWNER: todo outro papel recebe {@code 403 authorization.permission_denied} em todas as rotas.
 *
 * <p><b>Saber como se pode pagar</b> ({@code PAY-08}): {@code GET .../payment-options}: {@code 200
 * {environment, methods}}, só com os meios que funcionam agora. Um cartão vem com a chave pública
 * com que a página o cifra; sem ela, ele não está na lista.
 *
 * <p><b>Iniciar uma compra</b>: {@code POST .../payments} com {@code plan}, {@code method}, {@code
 * payerDocument} e, por cartão, {@code card} ({@link EncryptedCardRequest}), o token CSRF e uma
 * {@code Idempotency-Key}. O preço, a moeda e o período vêm do catálogo. O documento de quem paga e
 * o cartão cifrado são exigidos pelo provedor: seguem para ele e não são guardados aqui. A resposta
 * é um pagamento, novo ou o que já existia ({@code CreatePaymentUseCase} diz quando), com um {@code
 * Location}:
 *
 * <ul>
 *   <li>{@code 201} quando se sabe o que aconteceu: o Pix pode ser pago, ou a cobrança foi recusada
 *       ou cancelada, o que é um resultado da compra e não uma falha da requisição;
 *   <li>{@code 202} quando o provedor ainda não disse, ou a resposta dele se perdeu: {@code
 *       CREATED} ou {@code PROCESSING}. O cliente lê o pagamento de novo mais tarde e <strong>nunca
 *       inicia outra compra para descobrir</strong>;
 *   <li>{@code 400 provisioning.invalid_idempotency_key}, {@code payment.invalid_plan}, {@code
 *       payment.invalid_method}, {@code payment.invalid_payer_document}, {@code
 *       payment.card_required}, {@code payment.card_authentication_required}, {@code
 *       payment.invalid_card}, {@code payment.unexpected_field} (veja {@link CreatePaymentRequest})
 *       ou {@code request.validation_failed};
 *   <li>{@code 409 payment.idempotency_key_reused}, {@code payment.in_progress} ou {@code
 *       payment.plan_already_in_force}; nada foi cobrado por esta requisição;
 *   <li>{@code 422 payment.method_unavailable}: o provedor em uso não cobra por esse meio. Nada foi
 *       guardado nem pedido a ele;
 *   <li>{@code 429 request.rate_limited}: uma pessoa inicia poucas compras, e um programa que testa
 *       cartões roubados inicia muitas;
 *   <li>{@code 503 payment.purchases_unavailable} onde não há provedor; {@code 503
 *       payment.result_not_stored} quando a cobrança foi pedida e o resultado dela se perdeu aqui;
 *       {@code 503 payment.purchase_not_decided} quando o provedor foi consultado sobre a cobrança
 *       que já existia e a decisão sobre esta compra não pôde ser tomada. Nada foi cobrado, e o
 *       pagamento anterior pode ter mudado.
 * </ul>
 *
 * <p><b>Autenticar o portador de um cartão</b> ({@code PAY-09}): {@code POST
 * .../card-authentications}, sem corpo, com o token CSRF: {@code 200 {session, expiresAt}}, que a
 * página usa com a biblioteca do provedor antes de comprar por débito. Nada é cobrado nem gravado,
 * então não há chave de idempotência: repetir abre outra. {@code 422 payment.method_unavailable}
 * onde nenhum meio exige isso, {@code 429 request.rate_limited}, {@code 503
 * payment.purchases_unavailable} ou {@code 503 payment.card_authentication_unavailable}.
 *
 * <p><b>Ler</b>: {@code GET .../payments/{paymentId}}: {@code 200} com o pagamento como está
 * guardado agora, inclusive o código de um Pix sem desfecho. O cliente compara {@code expiresAt}
 * com o relógio: um Pix depois do prazo não pode mais ser pago, e continua {@code AWAITING_PAYMENT}
 * até a plataforma saber do provedor o que foi feito dele. {@code 404 payment.not_found} quando não
 * existe ou é de outra organização, igual nos dois casos.
 *
 * <p><b>Listar</b> ({@code PAY-10}): {@code GET .../payments?limit=50&cursor=}: {@code 200 {items,
 * nextCursor}}, do mais novo para o mais antigo, com desempate pelo identificador; {@code 400
 * payment.invalid_cursor}. Cada item também diz o que aconteceu com o dinheiro quando o estado
 * sozinho enganaria ({@link PaymentHistoryEntryResponse}), e nenhum traz o código de um Pix: para
 * continuar um pagamento aberto, leia-o no endereço dele.
 *
 * <p>Nenhuma rota confirma um pagamento nem ativa um plano, e nenhuma fará isso: só decorre de
 * perguntar ao provedor.
 */
public interface PaymentAPI {

  String PAYMENTS_PATH = "/app/api/v1/organizations/{tenantId}/payments";

  String PAYMENT_PATH = PAYMENTS_PATH + "/{paymentId}";

  String PAYMENT_OPTIONS_PATH = "/app/api/v1/organizations/{tenantId}/payment-options";

  String CARD_AUTHENTICATIONS_PATH = "/app/api/v1/organizations/{tenantId}/card-authentications";

  String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";

  @Tag(name = "Pagamentos")
  @Operation(
      operationId = "createPayment",
      summary = "Iniciar a contratação do PRO",
      description =
          "Somente OWNER. O preço, a moeda e o período vêm do catálogo; um valor enviado é"
              + " ignorado. Idempotente pela `Idempotency-Key`. Com uma cobrança em aberto do mesmo"
              + " método, devolve essa cobrança. Com uma de outro método, consulta o provedor sobre"
              + " ela: só cria a nova se aquela terminou sem dinheiro, e responde `409` se ela foi"
              + " paga ou ainda pode ser. Não ativa o plano: isso depende da confirmação do"
              + " provedor. O documento de quem paga e o cartão cifrado são repassados ao"
              + " provedor e não são guardados.")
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
        "payment.invalid_payer_document",
        "payment.card_required",
        "payment.card_authentication_required",
        "payment.invalid_card",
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
  @ProblemResponse(status = 422, codes = "payment.method_unavailable")
  @ProblemResponse(
      status = 503,
      codes = {
        "payment.purchases_unavailable",
        "payment.result_not_stored",
        "payment.purchase_not_decided"
      })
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
      operationId = "listPaymentOptions",
      summary = "Meios de pagamento disponíveis",
      description =
          "Somente OWNER. Os meios pelos quais se pode contratar agora, e em que ambiente; a lista"
              + " vem vazia onde não há contratação. Com `cardPublicKey`, a página cifra o cartão"
              + " com essa chave antes de enviá-lo. Um cartão cuja chave o provedor não informou não"
              + " aparece, e os outros meios continuam.")
  @ApiResponse(
      responseCode = "200",
      description = "Os meios disponíveis",
      content =
          @Content(
              schema = @Schema(implementation = PaymentOptionsResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"environment": "SANDBOX", "methods": [{"method": "PIX", "cardPublicKey": null}, {"method": "CREDIT_CARD", "cardPublicKey": "chave-publica-em-base64"}]}
                          """)))
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @GetMapping(path = PAYMENT_OPTIONS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  PaymentOptionsResponse options(TenantAccess access);

  @Tag(name = "Pagamentos")
  @Operation(
      operationId = "openCardAuthentication",
      summary = "Abrir a autenticação de um cartão",
      description =
          "Somente OWNER. Primeiro passo de uma compra por débito: o que volta vai para a"
              + " biblioteca do provedor, que conduz o 3DS com o banco do cliente e devolve o"
              + " `authenticationId` da compra. Não cobra e não grava nada, e pode ser repetido.")
  @ApiResponse(
      responseCode = "200",
      description = "A autenticação está aberta",
      content =
          @Content(
              schema = @Schema(implementation = CardAuthenticationResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"session": "sessao-do-provedor", "expiresAt": "2027-01-02T15:00:00Z"}
                          """)))
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @ProblemResponse(status = 422, codes = "payment.method_unavailable")
  @ProblemResponse(
      status = 503,
      codes = {"payment.purchases_unavailable", "payment.card_authentication_unavailable"})
  @PostMapping(path = CARD_AUTHENTICATIONS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  CardAuthenticationResponse openCardAuthentication(TenantAccess access);

  @Tag(name = "Pagamentos")
  @Operation(
      operationId = "listPayments",
      summary = "Histórico de pagamentos",
      description =
          "Somente OWNER. Mais recentes primeiro. O desfecho de um pagamento não muda, então"
              + " `divergences` e `reversals` dizem o que o `status` sozinho não diz. Em"
              + " `divergences`, o dinheiro que chegou e não comprou nada, com o que foi feito dele."
              + " Em `reversals`, o dinheiro devolvido ou contestado de um pagamento que comprou um"
              + " período e continua `CONFIRMED`. **Um pagamento `CONFIRMED` com a divergência"
              + " `DUPLICATE_PAYMENT` não iniciou período:** o PRO já estava em vigor, e a devolução"
              + " dele aparece na própria divergência. As duas listas costumam vir vazias. O código"
              + " de um Pix não vem aqui: para retomar uma cobrança em aberto, leia o pagamento pelo"
              + " `id`.")
  @ApiResponse(
      responseCode = "200",
      description = "Uma página do histórico",
      content =
          @Content(
              schema = @Schema(implementation = PaymentPageResponse.class),
              examples =
                  @ExampleObject(
                      value =
                          """
                          {"items": [{"id": "5f2d7c1e-8a4b-4c3d-9e6f-1a2b3c4d5e6f", "plan": "PRO", "method": "PIX", "status": "EXPIRED", "amountCents": 4990, "currency": "BRL", "periodDays": 30, "createdAt": "2026-12-29T14:30:00Z", "expiresAt": "2026-12-29T15:00:00Z", "confirmedAt": null,
                            "divergences": [{"reason": "LATE_PAYMENT", "amountCents": 4990, "currency": "BRL", "detectedAt": "2026-12-29T15:04:10Z", "outcome": "MONEY_RETURNED", "treatedAt": "2026-12-29T18:20:00Z"}],
                            "reversals": []}],
                           "nextCursor": null}
                          """)))
  @ProblemResponse(status = 400, codes = "payment.invalid_cursor")
  @ProblemResponse(status = 403, codes = "authorization.permission_denied")
  @GetMapping(path = PAYMENTS_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  PaymentPageResponse list(
      TenantAccess access,
      @Parameter(description = "Itens por página, de 1 a 100.")
          @RequestParam(name = "limit", defaultValue = "50")
          @Min(1)
          @Max(100)
          int limit,
      @Parameter(description = "Cursor opaco do `nextCursor` da página anterior.")
          @RequestParam(name = "cursor", required = false)
          String cursor);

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
