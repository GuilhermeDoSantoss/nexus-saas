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
 * Limita o tamanho do corpo de toda requisição (SEC-02): {@code 413 request.body_too_large} acima
 * de {@code nexus.security.request-body-limit}.
 *
 * <p>Por que a aplicação precisa de um limite próprio: o contêiner de servlets limita formulários e
 * cabeçalhos, mas não um corpo JSON, que ele leria inteiro para a memória, para o conversor. O
 * maior corpo legítimo é muito menor do que o limite (ver {@code application.yaml}).
 *
 * <p>São dois caminhos, porque um cliente pode declarar ou não o tamanho:
 *
 * <ul>
 *   <li>um {@code Content-Length} declarado acima do limite é recusado antes de qualquer outra
 *       coisa rodar;
 *   <li>um corpo sem tamanho declarado (transferência em blocos) é lido por um fluxo que conta e
 *       falha assim que o limite é passado, então a aplicação nunca guarda em memória mais do que o
 *       limite e uma leitura.
 * </ul>
 *
 * <p>O segundo caminho só enxerga o que é lido pela requisição. Um corpo multipart seria lido pelo
 * contêiner por trás dele, e gravado em disco, antes de a aplicação o ver. Nada aqui recebe
 * arquivos, então o framework não os separa ({@code spring.servlet.multipart.enabled} em {@code
 * application.yaml}), e um corpo assim é lido, e limitado, como qualquer outro. Uma operação que
 * receba um arquivo precisa de um limite próprio antes de isso ser ligado.
 *
 * <p>Ordem: logo depois do filtro de tradução de erros (que transforma a exceção no documento de
 * erro e a registra com o identificador de correlação) e antes das cadeias de segurança. Assim, um
 * corpo grande demais é recusado seja quem for que o envie, ao custo de comparar um tamanho.
 */
@Component
@Order(RequestBodyLimitFilter.ORDER)
final class RequestBodyLimitFilter extends OncePerRequestFilter {

  /**
   * Uma posição depois de {@code ProblemTranslationFilter} (maior precedência + 2), para a exceção
   * deste ser respondida por ele; e bem antes do Spring Security, que roda em {@code -100}.
   */
  static final int ORDER = Ordered.HIGHEST_PRECEDENCE + 3;

  private final long limit;

  /**
   * Cria o filtro.
   *
   * @param limit maior corpo aceito, em bytes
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
    // Um tamanho declarado dentro do limite é imposto pelo próprio contêiner: ele nunca entrega
    // mais bytes do que o declarado. Só um corpo de tamanho desconhecido precisa ser contado.
    chain.doFilter(declared < 0 ? new BoundedBodyRequest(request, limit) : request, response);
  }

  /** Requisição cujo fluxo do corpo falha quando já entregou mais do que o limite. */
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

  /** Conta os bytes entregues e falha acima do limite. */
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
