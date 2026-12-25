package com.guilhermedosantoss.nexus.audit.adapter.inbound.web;

import com.guilhermedosantoss.nexus.audit.application.dto.AuditCursor;
import com.guilhermedosantoss.nexus.audit.application.dto.AuditFilter;
import com.guilhermedosantoss.nexus.audit.application.dto.ListAuditEventsQuery;
import com.guilhermedosantoss.nexus.audit.application.usecase.ListAuditEventsUseCase;
import com.guilhermedosantoss.nexus.audit.domain.event.AuditShapes;
import com.guilhermedosantoss.nexus.shared.application.dto.PageRequest;
import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/**
 * Thin controller of {@link AuditAPI}: validates the filters against the trail's own shapes ({@link
 * AuditShapes}), binds the cursor to this organization and these filters, delegates and translates.
 * A filter of the wrong shape is refused here ({@code 400 audit.invalid_filter}) rather than sent
 * to the database to match nothing, so a typo is told apart from an empty result. Never cached: the
 * trail grows with every change.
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

  // A period whose end does not follow its start is a filter error, not a server error.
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
    try {
      return Optional.of(Instant.parse(value));
    } catch (DateTimeException notAnInstant) {
      throw new InvalidAuditFilterException();
    }
  }
}
