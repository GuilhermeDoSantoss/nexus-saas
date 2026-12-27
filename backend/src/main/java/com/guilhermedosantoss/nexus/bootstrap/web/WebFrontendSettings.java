package com.guilhermedosantoss.nexus.bootstrap.web;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Where the built interface is.
 *
 * <p>The interface is built by the frontend project and delivered next to the application, not
 * inside its archive: the container image copies the build output to a directory and names it here.
 * The setting has no default, like every other deployment-specific value of this application: a
 * deployment that does not say where the pages are fails to start instead of starting without them.
 *
 * @param root location of the build output, as a Spring resource location ending in a slash: {@code
 *     file:/application/web/} in the image, {@code file:../frontend/dist/} when the application
 *     runs on the host, {@code classpath:/web-fixture/} in the tests
 */
@ConfigurationProperties("nexus.web")
record WebFrontendSettings(String root) {

  WebFrontendSettings {
    if (root == null || root.isBlank()) {
      throw new IllegalArgumentException("nexus.web.root must be set");
    }
    // An explicit scheme: without one the value would be resolved against the servlet context,
    // and a typo would silently point at nothing.
    if (!root.startsWith("file:") && !root.startsWith("classpath:")) {
      throw new IllegalArgumentException("nexus.web.root must start with file: or classpath:");
    }
    // Spring resolves "root + name" only when the location is a directory, i.e. ends in a slash;
    // without it the last path segment would be replaced instead of extended.
    if (!root.endsWith("/")) {
      throw new IllegalArgumentException("nexus.web.root must end with a slash");
    }
  }
}
