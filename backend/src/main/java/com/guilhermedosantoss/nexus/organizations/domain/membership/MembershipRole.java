package com.guilhermedosantoss.nexus.organizations.domain.membership;

/**
 * The role a person holds in one organization (Blueprint, access control matrix).
 *
 * <p>The role is a fact of the membership, scoped to its organization: OWNER of one organization
 * and VIEWER of another are two independent memberships of the same identity. What each role may do
 * is decided by the permission matrix of the {@code access} module ({@code ACC-02}), never by code
 * that compares roles here; the order of the constants carries no meaning.
 *
 * <p>Stored as the constant name, checked by the {@code memberships_role_valid} constraint. Adding
 * a role is a product decision that changes the permission matrix, the constraint and this type in
 * the same change.
 */
public enum MembershipRole {
  OWNER,
  ADMIN,
  MANAGER,
  MEMBER,
  VIEWER
}
