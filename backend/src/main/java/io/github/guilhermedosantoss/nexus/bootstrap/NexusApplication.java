package io.github.guilhermedosantoss.nexus.bootstrap;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point of the modular monolith.
 *
 * <p>The class lives in the composition root, so component scanning is anchored explicitly at the
 * application base package instead of relying on the location of this class. Modules contribute
 * their own {@code @Configuration} classes from {@code adapter.config}; nothing here references a
 * module's internals.
 */
@SpringBootApplication(scanBasePackages = NexusApplication.BASE_PACKAGE)
public class NexusApplication {

  /** Root package of every module; also the anchor used by the architecture tests. */
  public static final String BASE_PACKAGE = "io.github.guilhermedosantoss.nexus";

  public static void main(String[] args) {
    SpringApplication.run(NexusApplication.class, args);
  }
}
