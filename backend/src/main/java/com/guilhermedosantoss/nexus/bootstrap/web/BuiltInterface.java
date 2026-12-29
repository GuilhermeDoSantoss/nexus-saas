package com.guilhermedosantoss.nexus.bootstrap.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

/**
 * The output of the frontend build, read as whole documents.
 *
 * <p>Reading a document is also the integrity check of the deployment: it fails when the document
 * is missing, or when it names a file under {@code /assets/} that does not exist. Every document is
 * read at startup, so a partial copy of the build is found then, not by the first visitor.
 */
final class BuiltInterface {

  /**
   * The files a built page loads: every {@code src} or {@code href} under {@code /assets/}. The
   * group is the file; a query string or a fragment after it is matched and left out, so such a
   * reference is still checked instead of being skipped.
   */
  private static final Pattern ASSET_REFERENCE =
      Pattern.compile("(?:src|href)=\"/(" + StaticPage.ASSETS_DIRECTORY + "[^\"?#]+)[^\"]*\"");

  private final ResourceLoader resources;
  private final String root;

  /**
   * Creates the reader.
   *
   * @param resources resolves the location
   * @param root location of the build output, ending in a slash ({@link WebFrontendSettings})
   */
  BuiltInterface(ResourceLoader resources, String root) {
    this.resources = resources;
    this.root = root;
  }

  /**
   * Reads one document and checks that every file it loads is there.
   *
   * @param file name relative to the root of the build output
   * @return the document
   * @throws IllegalStateException when the document or a file it loads is not in the build output
   */
  byte[] document(String file) {
    byte[] document = read(file);
    requireReferencedAssets(file, document);
    return document;
  }

  private byte[] read(String file) {
    Resource document = resources.getResource(root + file);
    if (!document.isReadable()) {
      throw new IllegalStateException(
          "Page %s was not found under nexus.web.root (%s). Build the interface (npm run build in"
                  .formatted(file, root)
              + " frontend/) or point NEXUS_WEB_ROOT at the build output.");
    }
    try {
      return document.getContentAsByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException("Page %s could not be read".formatted(file), e);
    }
  }

  private void requireReferencedAssets(String file, byte[] document) {
    Matcher reference = ASSET_REFERENCE.matcher(new String(document, StandardCharsets.UTF_8));
    while (reference.find()) {
      String asset = reference.group(1);
      if (!resources.getResource(root + asset).isReadable()) {
        throw new IllegalStateException(
            "Page %s loads /%s, which is not under nexus.web.root (%s): the build output is"
                    .formatted(file, asset, root)
                + " incomplete.");
      }
    }
  }
}
