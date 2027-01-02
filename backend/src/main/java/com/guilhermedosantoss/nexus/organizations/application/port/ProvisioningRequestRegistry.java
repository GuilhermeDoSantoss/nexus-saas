package com.guilhermedosantoss.nexus.organizations.application.port;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantContext;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.IdempotencyKey;
import com.guilhermedosantoss.nexus.shared.domain.idempotency.RequestFingerprint;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.Optional;

/**
 * O registro de idempotência da criação de organizações (ADR-014).
 *
 * <p>As duas operações rodam dentro da transação de criação, ligada à organização nova de {@code
 * context}. A identidade é sempre a do contexto: quem chama não pode registrar nem procurar uma
 * requisição em nome de outra pessoa.
 */
public interface ProvisioningRequestRegistry {

  /**
   * Registra esta tentativa para a identidade e a organização do contexto, como a primeira escrita
   * da transação.
   *
   * <p>Concorrência: se outra transação tem um registro ainda não confirmado com a mesma identidade
   * e chave, esta chamada espera por ela. Devolve {@code true} se esta tentativa é agora a
   * registrada, e {@code false} se já existe um registro confirmado com a mesma identidade e chave.
   */
  boolean register(TenantContext context, IdempotencyKey key, RequestFingerprint fingerprint);

  /**
   * O registro anterior da identidade do contexto com esta chave, lido pela função de consulta
   * restrita: a role de runtime não pode consultar a própria tabela.
   */
  Optional<PreviousProvisioning> previous(TenantContext context, IdempotencyKey key);

  /** O que uma tentativa anterior pediu e qual organização ela criou. */
  record PreviousProvisioning(RequestFingerprint fingerprint, TenantId organization) {}
}
