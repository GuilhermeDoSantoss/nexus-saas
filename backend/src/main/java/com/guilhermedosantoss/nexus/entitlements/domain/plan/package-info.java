/**
 * The product's plans ({@code ENT-01}): which plans exist and what each one allows.
 *
 * <p>The domain knows the plan codes and the rules about them; it never holds a limit. The numbers
 * (5 active projects for FREE, 50 for PRO) live in one place, the {@code plans} catalog in the
 * database, and are read from there, so a change of limit is a reviewed migration and not a
 * constant hidden in a class.
 */
package com.guilhermedosantoss.nexus.entitlements.domain.plan;
