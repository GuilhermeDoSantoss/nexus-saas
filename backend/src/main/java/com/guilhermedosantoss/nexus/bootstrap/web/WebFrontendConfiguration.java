package com.guilhermedosantoss.nexus.bootstrap.web;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ResourceLoader;
import org.springframework.http.CacheControl;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.handler.SimpleUrlHandlerMapping;

/**
 * Delivers the built interface: the pages of {@link StaticPage} and the files they load.
 *
 * <p>Two mappings, and nothing else of the build output is reachable:
 *
 * <ul>
 *   <li>each page, by its exact address, answered from memory ({@link StaticPageHandler});
 *   <li>{@code /assets/**}, answered from the {@code assets/} directory of the build. The framework
 *       resolves the file inside that directory only and refuses a path that leaves it.
 * </ul>
 *
 * <p>Who may call these addresses is decided by the security chain of the pages ({@code
 * HttpSecurityConfiguration}), which matches the same catalog; a mapping declared here without a
 * rule there stays denied by the catch-all chain.
 *
 * <p>The documents of {@link ErrorPage} are read here too, but have no mapping: the error rendering
 * sends them as the body of a refusal ({@link ErrorPages}).
 *
 * <p>Startup is the integrity check of the deployment: the application refuses to start when a
 * document of either catalog is missing, or names a file under {@code /assets/} that does not exist
 * ({@link BuiltInterface}). A partial copy of the build is found then, not by the first visitor.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WebFrontendSettings.class)
class WebFrontendConfiguration implements WebMvcConfigurer {

  /**
   * After the controllers (order 0), before the framework's own static resource mapping: a page
   * address is never answered by anything but its handler.
   */
  private static final int PAGE_MAPPING_ORDER = 1;

  /**
   * A file whose name contains a hash of its content never changes, so the browser may keep it for
   * a year without asking again.
   */
  private static final CacheControl IMMUTABLE_ASSET =
      CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();

  private final WebFrontendSettings settings;

  WebFrontendConfiguration(WebFrontendSettings settings) {
    this.settings = settings;
  }

  /**
   * Maps {@code /assets/**} to the assets directory of the build.
   *
   * <p>No {@code Last-Modified}: with a year of immutable caching there is nothing to revalidate,
   * and the header would only publish when the image was built.
   */
  @Override
  public void addResourceHandlers(ResourceHandlerRegistry registry) {
    registry
        .addResourceHandler(StaticPage.ASSETS_PATH_PATTERN)
        .addResourceLocations(settings.root() + StaticPage.ASSETS_DIRECTORY)
        .setCacheControl(IMMUTABLE_ASSET)
        .setUseLastModified(false);
  }

  /**
   * Maps each page of the catalog to a handler holding its document.
   *
   * @param resources resolves {@code nexus.web.root}
   * @return the mapping of the pages
   * @throws IllegalStateException when the build output is incomplete (see the class comment)
   */
  @Bean
  HandlerMapping staticPageHandlerMapping(ResourceLoader resources) {
    BuiltInterface build = new BuiltInterface(resources, settings.root());
    Map<String, Object> handlers = new LinkedHashMap<>();
    for (StaticPage page : StaticPage.values()) {
      handlers.put(page.path(), new StaticPageHandler(build.document(page.file())));
    }
    return new SimpleUrlHandlerMapping(handlers, PAGE_MAPPING_ORDER);
  }

  /**
   * The documents sent instead of the JSON problem to a person who opened an address that cannot be
   * answered. Read from the same build, under the same integrity check, as the pages.
   *
   * @param resources resolves {@code nexus.web.root}
   * @return the documents, in memory
   * @throws IllegalStateException when the build output is incomplete (see the class comment)
   */
  @Bean
  ErrorPages errorPages(ResourceLoader resources) {
    return new ErrorPages(new BuiltInterface(resources, settings.root())::document);
  }
}
