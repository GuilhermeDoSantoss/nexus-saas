/**
 * The single place where failures become HTTP responses: problems of RFC 9457 (Problem Details),
 * sent as they are to a program and as a page of the interface to a person who opened an address.
 *
 * <p>Modules throw transport-agnostic exceptions; this package owns the catalogue of problem types,
 * the mapping to status codes and the rule that nothing internal (stack trace, SQL, exception
 * message, data of another tenant) reaches the caller. No module declares its own exception
 * handler.
 */
package com.guilhermedosantoss.nexus.bootstrap.error;
