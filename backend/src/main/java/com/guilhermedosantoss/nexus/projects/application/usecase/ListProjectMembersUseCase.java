package com.guilhermedosantoss.nexus.projects.application.usecase;

import com.guilhermedosantoss.nexus.projects.application.dto.ListProjectMembersQuery;
import com.guilhermedosantoss.nexus.projects.application.dto.ProjectMember;
import com.guilhermedosantoss.nexus.shared.application.dto.KeysetSlice;
import com.guilhermedosantoss.nexus.shared.application.usecase.UseCase;

/**
 * The members assigned to a project the caller may read (PRJ-05), one page at a time. Whoever reads
 * the project sees who works on it; a project the caller may not read answers as absent.
 */
public interface ListProjectMembersUseCase
    extends UseCase<ListProjectMembersQuery, KeysetSlice<ProjectMember>> {}
