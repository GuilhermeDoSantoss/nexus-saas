package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.audit.application.usecase.ListAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditShapes;
import com.guilhermedosantoss.nexus.shared.adapter.inbound.web.ClientInstant;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controller fino de {@link AuditAPI}: confere os filtros com os formatos da própria trilha ({@link
 * AuditShapes}) e com a faixa de horas aceita ({@link ClientInstant}), amarra o cursor a esta
 * organização e a estes filtros, delega e traduz. Um filtro fora do formato é recusado aqui ({@code
 * 400 audit.invalid_filter}) em vez de ir ao banco e não encontrar nada: assim um erro de digitação
 * não se confunde com um resultado vazio. Nunca fica em cache, porque a trilha cresce a cada
 * mudança.
 */
@RestController
class AuditController implements AuditAPI {

  private final ListAuditEventsUseCase list;

  AuditController(ListAuditEventsUseCase list) {
    this.list = Objects.requireNonNull(list, "list");
  }

  @Override
  public ResponseEntity<AuditPageResponse> list(
      TenantAccess access,
      String action,
      String resourceType,
      String resourceId,
      String from,
      String to,
      int limit,
      String cursor) {
    TenantId tenantId = access.context().tenantId();
    AuditFilter filter =
        filter(
            shaped(action, AuditShapes::isAction),
            shaped(resourceType, AuditShapes::isResourceType),
            shaped(resourceId, AuditShapes::isResourceId),
            instant(from),
            instant(to));
    Optional<AuditCursor> after =
        cursor == null
            ? Optional.empty()
            : Optional.of(AuditCursorCodec.decode(cursor, tenantId, filter));
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(
            AuditPageResponse.of(
                list.execute(
                    new ListAuditEventsQuery(access, filter, new PageRequest<>(after, limit))),
                tenantId,
                filter));
  }

  // Um período cujo fim não vem depois do início é erro do filtro, e não do servidor.
  private static AuditFilter filter(
      Optional<String> action,
      Optional<String> resourceType,
      Optional<String> resourceId,
      Optional<Instant> from,
      Optional<Instant> to) {
    try {
      return new AuditFilter(action, resourceType, resourceId, from, to);
    } catch (IllegalArgumentException backwards) {
      throw new InvalidAuditFilterException();
    }
  }

  private static Optional<String> shaped(String value, Predicate<String> shape) {
    if (value == null) {
      return Optional.empty();
    }
    if (!shape.test(value)) {
      throw new InvalidAuditFilterException();
    }
    return Optional.of(value);
  }

  private static Optional<Instant> instant(String value) {
    if (value == null) {
      return Optional.empty();
    }
    return Optional.of(ClientInstant.parse(value).orElseThrow(InvalidAuditFilterException::new));
  }
}
