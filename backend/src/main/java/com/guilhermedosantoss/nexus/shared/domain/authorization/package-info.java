/**
 * Vocabulary of authorization inside an organization ({@code ACC-01}): the actions a member may ask
 * to perform, the facts a use case knows about the resource, and the outcome of a decision.
 *
 * <p>Plain Java, shared by every module so that any use case can formulate the question "may this
 * member do this here?". The answer is given only by the permission matrix of the {@code access}
 * module, behind the {@code PermissionGuard} contract.
 */
package com.guilhermedosantoss.nexus.shared.domain.authorization;
