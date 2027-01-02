package com.guilhermedosantoss.nexus.projects.adapter.inbound.web;

import com.guilhermedosantoss.nexus.projects.application.dto.GetOrganizationSummaryQuery;
import com.guilhermedosantoss.nexus.projects.application.usecase.GetOrganizationSummaryUseCase;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.util.Objects;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller fino de {@link OrganizationSummaryAPI}: converte, delega e traduz. O que cada papel
 * pode contar é decisão do caso de uso; nada aqui olha para o papel.
 */
@RestController
class OrganizationSummaryController implements OrganizationSummaryAPI {

  private final GetOrganizationSummaryUseCase summary;

  OrganizationSummaryController(GetOrganizationSummaryUseCase summary) {
    this.summary = Objects.requireNonNull(summary, "summary");
  }

  @Override
  public ResponseEntity<OrganizationSummaryResponse> summary(
      TenantAccess access, CalendarDay today) {
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            OrganizationSummaryResponse.of(
                summary.execute(new GetOrganizationSummaryQuery(access, today.value()))));
  }
}
