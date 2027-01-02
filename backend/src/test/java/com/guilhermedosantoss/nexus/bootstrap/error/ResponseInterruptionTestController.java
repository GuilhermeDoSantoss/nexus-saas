package com.guilhermedosantoss.nexus.bootstrap.error;

import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Duas rotas só de teste que começam uma resposta e depois param (API-06): uma escreve muito mais
 * do que um cliente lerá, para ele poder se desconectar no meio; a outra escreve o começo de um
 * corpo e depois falha. Nenhuma rota de produção transmite em partes hoje, então o comportamento do
 * tratamento de erros nessas duas situações é provado com estas.
 *
 * <p>Só está presente no contexto que define {@code nexus.test.response-interruption=true}, sob
 * {@code /app/test-support/}: a cadeia do navegador a protege como a qualquer rota do navegador (é
 * preciso uma sessão), e ela fica fora dos caminhos que o gerador do OpenAPI documenta.
 */
@RestController
@ConditionalOnProperty(name = "nexus.test.response-interruption", havingValue = "true")
class ResponseInterruptionTestController {

  static final String LONG = "/app/test-support/long-response";
  static final String FAILS_AFTER_START = "/app/test-support/fails-after-start";

  /** Cerca de 256 MB em partes de 64 KB: muito mais do que cabe em qualquer buffer de socket. */
  @GetMapping(LONG)
  void longResponse(HttpServletResponse response) throws IOException {
    response.setContentType("application/json");
    ServletOutputStream out = response.getOutputStream();
    byte[] chunk = new byte[64 * 1024];
    java.util.Arrays.fill(chunk, (byte) ' ');
    out.write('[');
    for (int i = 0; i < 4096; i++) {
      out.write(chunk);
      out.flush();
    }
    out.write(']');
  }

  /** O começo de um documento é enviado (a resposta está comprometida), e depois o método falha. */
  @GetMapping(FAILS_AFTER_START)
  void failsAfterStart(HttpServletResponse response) throws IOException {
    response.setContentType("application/json");
    response.getOutputStream().write("{\"partial\":".getBytes(StandardCharsets.UTF_8));
    response.flushBuffer();
    throw new IllegalStateException("failure after the response started");
  }
}
