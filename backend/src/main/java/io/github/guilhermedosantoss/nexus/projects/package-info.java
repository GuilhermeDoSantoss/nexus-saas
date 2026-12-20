/**
 * Projects module: projects, project membership and tasks, including optimistic concurrency.
 *
 * <p>Quota is never decided here: creation reserves a slot through the use cases published by the
 * {@code entitlements} module.
 */
package io.github.guilhermedosantoss.nexus.projects;
