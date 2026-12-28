package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.GetOrganizationSummaryQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.OrganizationSummary;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * The numbers the dashboard of an organization opens with ({@code WEB-05}, {@code GOV-41}): active
 * projects, tasks by status, overdue tasks and active members, each limited to what the caller may
 * read.
 *
 * <p>Every role may ask. OWNER and ADMIN get the whole organization; MANAGER, MEMBER and VIEWER get
 * the projects they take part in, and the answer says which of the two it is. The usage of the plan
 * and the recent activity are not here: they have their own readings and their own permissions
 * ({@code ENT-05}, {@code AUD-03}).
 */
public interface GetOrganizationSummaryUseCase
    extends UseCase<GetOrganizationSummaryQuery, OrganizationSummary> {}
