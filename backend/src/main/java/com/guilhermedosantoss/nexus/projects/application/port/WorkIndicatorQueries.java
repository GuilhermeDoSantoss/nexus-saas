package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.application.dto.ProjectReadScope;
import com.guilhermedosantoss.nexus.projects.application.dto.WorkIndicators;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.LocalDate;

/**
 * Counts projects and tasks for the summary of an organization ({@code WEB-05}).
 *
 * <p>Runs inside the tenant transaction of the organization. Which projects count is the
 * application's decision ({@link ProjectReadScope}), the same one the project list receives; this
 * port only translates it, so the numbers can never include a project the list would hide.
 */
public interface WorkIndicatorQueries {

  /**
   * The indicators of the projects of {@code scope}, counted by the database in one statement: no
   * project or task is loaded, whatever the size of the organization, and every number describes
   * the same instant.
   *
   * @param tenantId the organization; the transaction must be bound to it
   * @param reader the member reading; only {@link ProjectReadScope#ASSIGNED} looks at it
   * @param scope which projects the reader may read
   * @param today the reader's day: an open task is overdue when its due date is before it
   * @throws
   *     com.guilhermedosantoss.nexus.shared.application.port.TenantTransactionViolationException if
   *     no tenant transaction for {@code tenantId} is active
   */
  WorkIndicators indicators(
      TenantId tenantId, IdentityId reader, ProjectReadScope scope, LocalDate today);
}
