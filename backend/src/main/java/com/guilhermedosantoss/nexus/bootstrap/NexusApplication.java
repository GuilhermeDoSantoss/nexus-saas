package com.guilhermedosantoss.nexus.bootstrap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Ponto de entrada do monólito modular.
 *
 * <p>A classe vive na raiz de composição, então a varredura de componentes é ancorada
 * explicitamente no pacote base da aplicação, em vez de depender de onde esta classe está. Os
 * módulos trazem as próprias classes {@code @Configuration} em {@code adapter.config}; nada aqui
 * cita o interior de um módulo.
 */
@SpringBootApplication(scanBasePackages = NexusApplication.BASE_PACKAGE)
public class NexusApplication {

  /** Pacote raiz de todos os módulos; é também a âncora que os testes de arquitetura usam. */
  public static final String BASE_PACKAGE = "com.guilhermedosantoss.nexus";

  public static void main(String[] args) {
    SpringApplication.run(NexusApplication.class, args);
  }
}
