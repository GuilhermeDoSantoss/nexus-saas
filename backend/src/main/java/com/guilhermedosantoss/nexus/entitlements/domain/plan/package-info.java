/**
 * The product's plans ({@code ENT-01}, {@code PAY-01}): which plans exist, what each one allows and
 * what the paid one costs.
 *
 * <p>The domain knows the plan codes and the rules about them; it never holds a limit, a price or a
 * period. The numbers live in one place, the {@code plans} catalog in the database, and are read
 * from there, so a change of any of them is a reviewed migration and not a constant hidden in a
 * class.
 */
package com.guilhermedosantoss.nexus.entitlements.domain.plan;
