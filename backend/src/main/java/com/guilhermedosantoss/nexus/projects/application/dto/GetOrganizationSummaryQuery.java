package com.guilhermedosantoss.nexus.projects.application.dto;

import com.guilhermedosantoss.nexus.shared.application.dto.TenantAccess;
import java.time.LocalDate;
import java.util.Objects;

/**
 * Who asks for the summary of an organization, and which day it is for that person.
 *
 * @param access the resolved access of the caller to the organization
 * @param today the calendar day of the reader. A due date is a day without an hour or a time zone
 *     ({@code GOV-13}), so whether it has passed depends on where the reader is: the server cannot
 *     know it, and the day is therefore part of the question. It only moves the limit of a count
 *     over tasks the caller may read, so a wrong or false day reveals nothing
 */
public record GetOrganizationSummaryQuery(TenantAccess access, LocalDate today) {

  public GetOrganizationSummaryQuery {
    Objects.requireNonNull(access, "access");
    Objects.requireNonNull(today, "today");
  }
}
