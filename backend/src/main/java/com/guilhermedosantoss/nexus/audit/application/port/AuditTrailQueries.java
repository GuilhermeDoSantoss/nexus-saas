package com.guilhermedosantoss.nexus.audit.application.port;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditAction;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditEntry;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.util.List;

/**
 * Lê a trilha de auditoria (AUD-03), à parte de {@link AuditTrail}, que só acrescenta: a leitura
 * não precisa de escrita, nem a escrita de leitura. Roda dentro da transação de tenant só de
 * leitura de {@code tenantId}; o Row-Level Security mantém fora de alcance toda linha de outra
 * organização.
 */
public interface AuditTrailQueries {

  /**
   * No máximo {@code page.rowsToRead()} eventos da organização que atendem a {@code filter}, do
   * mais recente ao mais antigo, com empate pelo identificador em ordem decrescente, estritamente
   * depois de {@code page.after()} quando presente. É um comando só: os filtros são aplicados antes
   * do limite, então uma página filtrada nunca fica curta por ter contado linhas que não atendiam.
   * O nome do autor fica vazio para quem chama preencher.
   *
   * <p>Eventos financeiros ({@link AuditAction#financial()}) nunca estão entre eles, nem quando o
   * filtro nomeia um: a resposta é vazia, como para qualquer coisa que não aconteceu.
   */
  List<AuditEntry> page(TenantId tenantId, AuditFilter filter, PageRequest<AuditCursor> page);
}
