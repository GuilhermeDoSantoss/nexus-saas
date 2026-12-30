package com.guilhermedosantoss.nexus.bootstrap.security;

import com.guilhermedosantoss.nexus.bootstrap.error.RequestBodyTooLargeException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bounds the size of every request body (SEC-02): {@code 413 request.body_too_large} above {@code
 * nexus.security.request-body-limit}.
 *
 * <p>Why the application needs its own limit: the servlet container limits form posts and headers,
 * not a JSON body, which it would read whole into memory for the converter. The largest legitimate
 * body is far smaller than the limit (see {@code application.yaml}).
 *
 * <p>Two paths, because a client may or may not declare the length:
 *
 * <ul>
 *   <li>a declared {@code Content-Length} above the limit is refused before anything else runs;
 *   <li>a body without a declared length (chunked transfer) is read through a counting stream that
 *       fails as soon as the limit is passed, so the application never buffers more than the limit
 *       plus one read.
 * </ul>
 *
 * <p>The second path only sees what is read through the request. A multipart body would be read by
 * the container behind it, and written to disk, before the application looked at it. Nothing here
 * takes files, so the framework does not take them apart ({@code spring.servlet.multipart.enabled}
 * in {@code application.yaml}), and such a body is read, and bounded, like any other. An operation
 * that receives a file needs a limit of its own before that is turned on.
 *
 * <p>Ordering: right after the error translation filter (which turns the exception into the error
 * document and logs it with the correlation id) and before the security filter chains, so an
 * oversized body is refused whoever sends it, at the cost of a length comparison.
 */
@Component
@Order(RequestBodyLimitFilter.ORDER)
final class RequestBodyLimitFilter extends OncePerRequestFilter {

  /**
   * One position after {@code ProblemTranslationFilter} (highest precedence + 2), so its exception
   * is rendered by it; far before Spring Security, which runs at {@code -100}.
   */
  static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 3;

  private final long limit;

  /**
   * Creates the filter.
   *
   * @param limit largest body accepted, in bytes
   */
  RequestBodyLimitFilter(@Value("${nexus.security.request-body-limit}") DataSize limit) {
    if (limit.toBytes() < 1) {
      throw new IllegalArgumentException("nexus.security.request-body-limit must be positive");
    }
    this.limit = limit.toBytes();
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long declared = request.getContentLengthLong();
    if (declared > limit) {
      throw new RequestBodyTooLargeException();
    }
    // A declared length within the limit is enforced by the container itself: it never delivers
    // more bytes than declared. Only a body of unknown length needs counting.
    chain.doFilter(declared < 0 ? new BoundedBodyRequest(request, limit) : request, response);
  }

  /** Request whose body stream fails once it has delivered more than the limit. */
  private static final class BoundedBodyRequest extends HttpServletRequestWrapper {

    private final long limit;
    private ServletInputStream stream;

    BoundedBodyRequest(HttpServletRequest request, long limit) {
      super(request);
      this.limit = limit;
    }

    @Override
    public ServletInputStream getInputStream() throws IOException {
      if (stream == null) {
        stream = new BoundedInputStream(super.getInputStream(), limit);
      }
      return stream;
    }

    @Override
    public BufferedReader getReader() throws IOException {
      String encoding = getCharacterEncoding();
      Charset charset = encoding == null ? StandardCharsets.UTF_8 : Charset.forName(encoding);
      return new BufferedReader(new InputStreamReader(getInputStream(), charset));
    }
  }

  /** Counts the bytes delivered and fails past the limit. */
  private static final class BoundedInputStream extends ServletInputStream {

    private final ServletInputStream delegate;
    private final long limit;
    private long delivered;

    BoundedInputStream(ServletInputStream delegate, long limit) {
      this.delegate = delegate;
      this.limit = limit;
    }

    @Override
    public int read() throws IOException {
      int value = delegate.read();
      if (value >= 0) {
        count(1);
      }
      return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      int read = delegate.read(buffer, offset, length);
      if (read > 0) {
        count(read);
      }
      return read;
    }

    @Override
    public boolean isFinished() {
      return delegate.isFinished();
    }

    @Override
    public boolean isReady() {
      return delegate.isReady();
    }

    @Override
    public void setReadListener(ReadListener listener) {
      delegate.setReadListener(listener);
    }

    private void count(int bytes) {
      delivered += bytes;
      if (delivered > limit) {
        throw new RequestBodyTooLargeException();
      }
    }
  }
}
