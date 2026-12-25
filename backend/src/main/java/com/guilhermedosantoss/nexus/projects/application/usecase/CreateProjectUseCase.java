package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.CreateProjectCommand;
import com.guilhermedosantoss.nexus.projects.application.dto.CreatedProject;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * Creates a project within the organization's plan quota (PRJ-01, ENT-02, FR-PRJ-01).
 *
 * <p>Allowed to OWNER, ADMIN and MANAGER by the permission matrix ({@code PROJECT_CREATE}). The
 * project, the quota slot, the creator's assignment and the audit event are written in one tenant
 * transaction: all of them exist, or none does.
 *
 * <p><b>Outcomes.</b> {@code 403 authorization.permission_denied} for a role without the
 * permission, including a role lost during the request; {@code 404 tenant.not_found} when the
 * membership was revoked during the request; {@code 400 project.invalid_name} or {@code
 * project.invalid_description}; {@code 409 entitlements.quota_exceeded} at the plan's limit; {@code
 * 503} when the quota row stays locked past the bound or the database is unavailable.
 *
 * <p>Not idempotent: two identical requests create two projects, each taking a slot. No contract
 * asks for a creation key yet; the alternatives are recorded in the checklist.
 */
public interface CreateProjectUseCase extends UseCase<CreateProjectCommand, CreatedProject> {}
