package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.GetEntitlementSummaryUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller fino de {@link EntitlementAPI}: delega ao único caso de uso do resumo e lhe dá a forma
 * de cada rota. As respostas nunca são guardadas por um cache ({@code no-store}): mudam a cada
 * criação e arquivamento de projeto, e um número de vagas antigo enganaria quem está prestes a
 * criar um. Os cabeçalhos padrão do Spring Security já enviam {@code no-store} em toda resposta;
 * aqui isso também é dito para estas continuarem fora de cache mesmo que aqueles padrões sejam
 * afrouxados para outras rotas.
 */
@RestController
class EntitlementController implements EntitlementAPI {

  private final GetEntitlementSummaryUseCase summary;

  EntitlementController(GetEntitlementSummaryUseCase summary) {
    this.summary = Objects.requireNonNull(summary, "summary");
  }

  @Override
  public ResponseEntity<UsageResponse> usage(TenantAccess access) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(UsageResponse.of(summary.execute(access)));
  }

  @Override
  public ResponseEntity<SubscriptionResponse> subscription(TenantAccess access) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(SubscriptionResponse.of(summary.execute(access)));
  }
}
