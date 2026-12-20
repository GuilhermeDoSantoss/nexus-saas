/**
 * Access module: authenticated principal (issuer + subject), permission matrix and tenant
 * resolution.
 *
 * <p>Owns no tables. It reads memberships through the use cases published by the {@code
 * organizations} module and implements the authorization contract declared in {@code shared}.
 */
package io.github.guilhermedosantoss.nexus.access;
