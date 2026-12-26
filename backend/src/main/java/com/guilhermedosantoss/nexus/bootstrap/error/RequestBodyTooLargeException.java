package com.guilhermedosantoss.nexus.bootstrap.error;

import java.io.Serial;

/**
 * The request body is larger than the API accepts (SEC-02). Answered {@code 413
 * request.body_too_large}.
 *
 * <p>Unchecked on purpose. It is thrown either before the request reaches the application (a
 * declared {@code Content-Length} above the limit) or from inside the body stream while a converter
 * reads it (a body without a declared length that grows past the limit). An {@code IOException}
 * would be read as "the client went away" by the error filter and by the converters, and the caller
 * would receive {@code 400} or nothing instead of {@code 413}. The message is fixed.
 */
public final class RequestBodyTooLargeException extends RuntimeException {

  @Serial private static final long serialVersionUID = 1L;

  public RequestBodyTooLargeException() {
    super("Request body too large", null, false, false);
  }
}
