/**
 * Membership: the link between one global identity and one organization, with the role the person
 * holds there and whether the link is still in force ({@code ORG-06}).
 *
 * <p>Four concepts are kept apart on purpose. Authentication establishes who the person is (the
 * identity, global). The membership establishes that this person belongs to this organization, and
 * with which role. Authorization (the permission matrix, {@code ACC-02}) decides what that role may
 * do. The tenant context decides which organization a transaction works on, and PostgreSQL
 * Row-Level Security enforces it. A membership grants nothing by itself outside its own
 * organization, and a revoked membership grants nothing at all.
 */
package com.guilhermedosantoss.nexus.organizations.domain.membership;
