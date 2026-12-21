/**
 * Organization: the customer company that owns its data on the platform, and the unit of data
 * isolation (the tenant).
 *
 * <p>"Organization" is the product term; "tenant" is the data term. They are the same thing, so the
 * aggregate is identified by {@code TenantId} and stored in the {@code tenants} table: a second
 * identifier with the same meaning would let two values drift apart. An organization grants nothing
 * by itself: people reach it through memberships, which are a separate concept.
 */
package com.guilhermedosantoss.nexus.organizations.domain.organization;
