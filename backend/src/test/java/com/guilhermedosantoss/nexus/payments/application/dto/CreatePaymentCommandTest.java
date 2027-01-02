package com.guilhermedosantoss.nexus.payments.application.dto;

import static org.assertj.core.api.Assertions.assertThat;

import com.guilhermedosantoss.nexus.payments.domain.payment.PaidPlan;
import com.guilhermedosantoss.nexus.payments.domain.payment.PaymentMethod;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantRole;
import com.guilhermedosantoss.nexus.testsupport.SyntheticPayer;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** O pedido de compra passa por quem poderia escrevê-lo num log: o texto dele não pode contar. */
class CreatePaymentCommandTest {

  private static final String KEY = "chave-da-tentativa-0001";

  /** A chave repete a compra, e o documento e o cartão são de quem paga; o resto é diagnóstico. */
  @Test
  void theTextHidesTheKeyAndWhoPays() {
    CreatePaymentCommand command =
        new CreatePaymentCommand(
            new TenantAccess(
                new TenantContext(
                    new TenantId(UUID.randomUUID()), new IdentityId(UUID.randomUUID())),
                TenantRole.OWNER),
            KEY,
            PaidPlan.PRO,
            PaymentMethod.CREDIT_CARD,
            SyntheticPayer.WITH_CARD);

    assertThat(command.toString())
        .contains("PRO", "CREDIT_CARD")
        .doesNotContain(KEY)
        .doesNotContain(SyntheticPayer.CPF)
        .doesNotContain(SyntheticPayer.ENCRYPTED_CARD)
        .doesNotContain(SyntheticPayer.CARD_HOLDER);
  }
}
