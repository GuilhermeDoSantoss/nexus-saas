/**
 * Transport-agnostic vocabulary for failures: a stable {@link
 * com.guilhermedosantoss.nexus.shared.domain.error.ErrorCode code}, a {@link
 * com.guilhermedosantoss.nexus.shared.domain.error.ErrorCategory category} and the base exception
 * every module extends.
 *
 * <p>Nothing here knows about HTTP. The translation to a status code and to a response body is done
 * once, in the composition root, so domain and application code can never depend on the transport.
 */
package com.guilhermedosantoss.nexus.shared.domain.error;
