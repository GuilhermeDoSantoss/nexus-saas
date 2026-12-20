package com.guilhermedosantoss.nexus.bootstrap.error;

/**
 * One entry of the {@code details} extension: a single field or parameter that was rejected.
 *
 * <p>The rejected value is deliberately absent. Echoing it would copy whatever the caller sent,
 * including a password or a card number, into the response and into every system that stores it.
 *
 * @param field property path or parameter name; {@code null} when the violation concerns the
 *     request as a whole
 * @param code name of the violated rule (for example {@code NotBlank}), stable enough for a client
 *     to translate
 * @param message human-readable explanation of the rule
 */
record ProblemViolation(String field, String code, String message) {}
