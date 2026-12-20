/**
 * Fixture trees for the architecture rule tests. They are deliberately located OUTSIDE the
 * application base package so component scanning never picks them up, and they contain no
 * behaviour: only the dependencies each rule must accept ({@code compliant}) or report ({@code
 * violating}).
 */
package io.github.guilhermedosantoss.architecturefixture;
