package com.guilhermedosantoss.nexus.bootstrap.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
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
 * <p>Startup is the integrity check of the deployment: the application refuses to start when a page
 * of the catalog is missing, or when a page names a file under {@code /assets/} that does not
 * exist. A partial copy of the build is found then, not by the first visitor.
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

  /**
   * The files a built page loads: every {@code src} or {@code href} under {@code /assets/}. The
   * group is the file; a query string or a fragment after it is matched and left out, so such a
   * reference is still checked instead of being skipped.
   */
  private static final Pattern ASSET_REFERENCE =
      Pattern.compile("(?:src|href)=\"/(" + StaticPage.ASSETS_DIRECTORY + "[^\"?#]+)[^\"]*\"");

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
    Map<String, Object> handlers = new LinkedHashMap<>();
    for (StaticPage page : StaticPage.values()) {
      byte[] document = read(resources, page);
      requireReferencedAssets(resources, page, document);
      handlers.put(page.path(), new StaticPageHandler(document));
    }
    return new SimpleUrlHandlerMapping(handlers, PAGE_MAPPING_ORDER);
  }

  private byte[] read(ResourceLoader resources, StaticPage page) {
    Resource document = resources.getResource(settings.root() + page.file());
    if (!document.isReadable()) {
      throw new IllegalStateException(
          "Page %s was not found under nexus.web.root (%s). Build the interface (npm run build in"
                  .formatted(page.file(), settings.root())
              + " frontend/) or point NEXUS_WEB_ROOT at the build output.");
    }
    try {
      return document.getContentAsByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException("Page %s could not be read".formatted(page.file()), e);
    }
  }

  private void requireReferencedAssets(ResourceLoader resources, StaticPage page, byte[] document) {
    Matcher reference = ASSET_REFERENCE.matcher(new String(document, StandardCharsets.UTF_8));
    while (reference.find()) {
      String file = reference.group(1);
      if (!resources.getResource(settings.root() + file).isReadable()) {
        throw new IllegalStateException(
            "Page %s loads /%s, which is not under nexus.web.root (%s): the build output is"
                    .formatted(page.file(), file, settings.root())
                + " incomplete.");
      }
    }
  }
}
