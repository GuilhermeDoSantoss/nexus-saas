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
 * Entrega a interface construída: as páginas de {@link StaticPage} e os arquivos que elas carregam.
 *
 * <p>São dois mapeamentos, e nada mais da saída do build é alcançável:
 *
 * <ul>
 *   <li>cada página, pelo endereço exato, respondida da memória ({@link StaticPageHandler});
 *   <li>{@code /assets/**}, respondido do diretório {@code assets/} do build. O framework só
 *       resolve o arquivo dentro desse diretório e recusa um caminho que saia dele.
 * </ul>
 *
 * <p>Quem pode chamar estes endereços é decidido pela cadeia de segurança das páginas ({@code
 * HttpSecurityConfiguration}), que usa o mesmo catálogo; um mapeamento declarado aqui sem regra lá
 * continua negado pela cadeia que recusa todo o resto.
 *
 * <p>Os documentos de {@link ErrorPage} também são lidos aqui, mas não têm mapeamento: a montagem
 * do erro os envia como corpo de uma recusa ({@link ErrorPages}).
 *
 * <p>A subida é a conferência de integridade da implantação: a aplicação se recusa a subir quando
 * um documento de qualquer dos catálogos falta, ou cita um arquivo de {@code /assets/} que não
 * existe ({@link BuiltInterface}). Uma cópia incompleta do build é descoberta ali, e não pelo
 * primeiro visitante.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WebFrontendSettings.class)
class WebFrontendConfiguration implements WebMvcConfigurer {

  /**
   * Depois dos controllers (ordem 0) e antes do mapeamento de recursos estáticos do framework: o
   * endereço de uma página nunca é respondido por outra coisa que não o handler dela.
   */
  private static final int PAGE_MAPPING_ORDER = 1;

  /**
   * Um arquivo cujo nome contém um hash do conteúdo nunca muda, então o navegador pode guardá-lo
   * por um ano sem perguntar de novo.
   */
  private static final CacheControl IMMUTABLE_ASSET =
      CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable();

  private final WebFrontendSettings settings;

  WebFrontendConfiguration(WebFrontendSettings settings) {
    this.settings = settings;
  }

  /**
   * Mapeia {@code /assets/**} para o diretório de arquivos do build.
   *
   * <p>Sem {@code Last-Modified}: com um ano de cache imutável não há o que revalidar, e o
   * cabeçalho só publicaria quando a imagem foi construída.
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
   * Mapeia cada página do catálogo para um handler que tem o documento dela.
   *
   * @param resources resolve {@code nexus.web.root}
   * @return o mapeamento das páginas
   * @throws IllegalStateException quando a saída do build está incompleta (ver o comentário da
   *     classe)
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
   * Os documentos enviados no lugar do problema em JSON a quem abriu um endereço que não pode ser
   * respondido. São lidos do mesmo build, sob a mesma conferência de integridade das páginas.
   *
   * @param resources resolve {@code nexus.web.root}
   * @return os documentos, em memória
   * @throws IllegalStateException quando a saída do build está incompleta (ver o comentário da
   *     classe)
   */
  @Bean
  ErrorPages errorPages(ResourceLoader resources) {
    return new ErrorPages(new BuiltInterface(resources, settings.root())::document);
  }
}
