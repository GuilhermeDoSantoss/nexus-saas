package com.guilhermedosantoss.nexus.bootstrap.error;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;

/**
 * What the client sent, as opposed to what the request says while an error is being rendered.
 *
 * <p>When the servlet container renders an error it dispatches the request again, to the error
 * page: the path becomes the one of that page and the method becomes {@code GET}, whatever was
 * sent. Code that reads them directly would report the wrong address, log the wrong method, and
 * take a refused {@code DELETE} for a person opening an address. The Servlet specification keeps
 * the original values in request attributes, which exist only during that dispatch.
 */
final class OriginalRequest {

  private OriginalRequest() {}

  /**
   * Method the client used.
   *
   * @param request the request being answered, on any dispatch
   * @return the method, as sent
   */
  static String methodOf(HttpServletRequest request) {
    return original(request, RequestDispatcher.ERROR_METHOD, request.getMethod());
  }

  /**
   * Path the client asked for, without the query string.
   *
   * @param request the request being answered, on any dispatch
   * @return the path, undecoded; {@code null} for a request the container refused before it could
   *     read the request line
   */
  static String pathOf(HttpServletRequest request) {
    return original(request, RequestDispatcher.ERROR_REQUEST_URI, request.getRequestURI());
  }

  private static String original(HttpServletRequest request, String attribute, String current) {
    return request.getAttribute(attribute) instanceof String sent ? sent : current;
  }
}
