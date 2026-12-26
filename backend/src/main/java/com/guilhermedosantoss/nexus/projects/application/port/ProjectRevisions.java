package com.guilhermedosantoss.nexus.projects.application.port;

import com.guilhermedosantoss.nexus.projects.domain.project.Project;
import com.guilhermedosantoss.nexus.projects.domain.project.ProjectId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.IdentityId;
import com.guilhermedosantoss.nexus.shared.domain.tenant.TenantId;
import java.time.Instant;
import java.util.Optional;

/**
 * Revision of a project's name and description (PRJ-03) and its archiving (PRJ-04).
 *
 * <p>Every method runs inside the read-write tenant transaction of the project's organization and
 * fails outside one.
 *
 * <p><b>Lock order.</b> {@link #lockForChange} takes the project row first, before the caller locks
 * its membership: the global order of ADR-006 puts {@code projects} before {@code memberships}, and
 * {@code memberships} before {@code project_members} and {@code tasks}. Any flow that changes a
 * project's assignments (PRJ-05) must lock the project row first as well; that is what keeps the
 * assignment read here valid until commit without locking the assignment row itself.
 */
public interface ProjectRevisions {

  /**
   * The project, locked against concurrent changes until the transaction ends, with whether {@code
   * changer} is assigned to it; empty when no project of the organization has that identifier.
   */
  Optional<LockedProject> lockForChange(TenantId tenantId, ProjectId projectId, IdentityId changer);

  /**
   * Stores the revised name and description, only if the stored version is still {@code
   * readVersion}: the comparison is part of the update itself, so no change is silently lost. The
   * database moves the version and the change time.
   *
   * @return the new version and change time, or empty when the version no longer matched
   */
  Optional<Revision> revise(Project revised, long readVersion);

  /**
   * The project locked for share with the writer's assignment, for a change of its tasks ({@code
   * TSK-02}): other task writers of the same project pass, while a change or an archive of the
   * project (which lock it for update) waits until this transaction ends. That is what keeps a task
   * from being written into a project archived in the meantime. Same bound on the wait as {@link
   * #lockForChange}.
   *
   * @return empty when no project of the organization has that identifier
   */
  Optional<LockedProject> lockAgainstArchive(
      TenantId tenantId, ProjectId projectId, IdentityId writer);

  /**
   * Stores the archiving of a project, only if the stored version is still {@code readVersion}. The
   * database stamps when it was archived and moves the version and the change time.
   *
   * @return the new version and change time, or empty when the version no longer matched
   */
  Optional<Revision> archive(Project archived, long readVersion);

  /**
   * A project read for change.
   *
   * @param project the stored project
   * @param version its stored version
   * @param createdAt the database's time of its creation
   * @param updatedAt the database's time of its last revision
   * @param changerAssigned whether the member changing it takes part in it
   */
  record LockedProject(
      Project project,
      long version,
      Instant createdAt,
      Instant updatedAt,
      boolean changerAssigned) {}

  /**
   * What the database stored for a revision.
   *
   * @param version the new version
   * @param updatedAt the database's time of the revision
   */
  record Revision(long version, Instant updatedAt) {}
}
