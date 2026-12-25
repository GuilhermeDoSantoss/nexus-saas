package com.guilhermedosantoss.nexus.entitlements.adapter.inbound.web;

import com.guilhermedosantoss.nexus.entitlements.application.usecase.GetEntitlementSummaryUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin controller of {@link EntitlementAPI}: delegates to the one summary use case and shapes it
 * for each route. The answers are never stored by a cache ({@code no-store}): they change with
 * every creation and archive of a project, and a stale "slots left" would mislead whoever is about
 * to create one. Spring Security's default headers already send {@code no-store} on every response;
 * it is stated here too so these answers stay uncached even if those defaults are relaxed for other
 * routes.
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
