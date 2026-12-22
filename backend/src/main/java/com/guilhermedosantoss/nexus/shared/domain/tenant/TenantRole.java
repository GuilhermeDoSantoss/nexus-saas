package com.guilhermedosantoss.nexus.shared.domain.tenant;

/**
 * Role of an identity inside one organization, as the authorization contract names it.
 *
 * <p>The five roles of the Blueprint. A role is always relative to one tenant: the same identity
 * can be {@link #OWNER} of one organization and {@link #VIEWER} of another, and nothing granted by
 * one role crosses to another organization.
 *
 * <p>This type only names the role. What each role may do is decided by the permission matrix of
 * the {@code access} module ({@code ACC-01}), deny-by-default; nothing here grants a permission.
 *
 * <p>Why it lives in the shared kernel: the tenant access resolver hands the role to callers of
 * every module, and the matrix that interprets it is domain code of {@code access}, which may only
 * depend on domain types. The {@code organizations} module keeps its own membership role and maps
 * it to this one explicitly; a test fails if the two sets ever diverge.
 */
public enum TenantRole {
  OWNER,
  ADMIN,
  MANAGER,
  MEMBER,
  VIEWER
}
