/**
 * The permission matrix of the platform ({@code ACC-01}): which role may perform which action, and
 * under which condition on the resource.
 *
 * <p>Plain Java, fixed in code and reviewed like code. It is not stored in the database and not
 * configurable at runtime: a change of the matrix is a change of the product's security, made
 * through a pull request with its tests.
 */
package com.guilhermedosantoss.nexus.access.domain.authorization;
