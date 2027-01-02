package com.guilhermedosantoss.nexus.bootstrap.web;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;

/**
 * A saída do build do frontend, lida em documentos inteiros.
 *
 * <p>Ler um documento é também a conferência de integridade da implantação: falha quando o
 * documento não existe, ou quando cita um arquivo de {@code /assets/} que não existe. Todo
 * documento é lido na subida, então uma cópia incompleta do build é descoberta ali, e não pelo
 * primeiro visitante.
 */
final class BuiltInterface {

  /**
   * Os arquivos que uma página do build carrega: todo {@code src} ou {@code href} de {@code
   * /assets/}. O grupo é o arquivo; uma query string ou um fragmento depois dele é reconhecido e
   * deixado de fora, então a referência ainda é conferida, em vez de pulada.
   */
  private static final Pattern ASSET_REFERENCE =
      Pattern.compile("(?:src|href)=\"/(" + StaticPage.ASSETS_DIRECTORY + "[^\"?#]+)[^\"]*\"");

  private final ResourceLoader resources;
  private final String root;

  /**
   * Cria o leitor.
   *
   * @param resources resolve a localização
   * @param root localização da saída do build, terminada em barra ({@link WebFrontendSettings})
   */
  BuiltInterface(ResourceLoader resources, String root) {
    this.resources = resources;
    this.root = root;
  }

  /**
   * Lê um documento e confere que todo arquivo que ele carrega está lá.
   *
   * @param file nome relativo à raiz da saída do build
   * @return o documento
   * @throws IllegalStateException quando o documento, ou um arquivo que ele carrega, não está na
   *     saída do build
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
