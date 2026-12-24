package com.guilhermedosantoss.nexus.projects.domain.project;

/**
 * Lifecycle of a project (DOMAIN_RULES section 1). Only {@link #ACTIVE} counts in the plan's quota.
 * A project is created active; archiving (PRJ-04) is the only way to {@link #ARCHIVED}, and nothing
 * leads back in the proposed scope.
 */
public enum ProjectStatus {
  ACTIVE,
  ARCHIVED
}
