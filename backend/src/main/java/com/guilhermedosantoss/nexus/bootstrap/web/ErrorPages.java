package com.guilhermedosantoss.nexus.bootstrap.web;

import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.Map;
import java.util.function.Function;
import org.springframework.web.util.HtmlUtils;

/**
 * Os documentos de {@link ErrorPage}, lidos uma vez na subida e mantidos em memória.
 *
 * <p>Ficam em memória por um motivo mais forte do que o das páginas do catálogo: eles são enviados
 * quando algo já vai mal, então enviá-los não pode depender de nada que também possa falhar, como o
 * sistema de arquivos. Um documento que falta impede a aplicação de subir, em vez de aparecer no
 * meio de uma indisponibilidade.
 */
public final class ErrorPages {

  /**
   * Onde um documento quer o código de suporte, escrito assim no HTML do projeto do frontend. Um
   * documento sem ele simplesmente não mostra código.
   */
  static final String SUPPORT_CODE_MARK = "{{supportCode}}";

  private final Map<ErrorPage, String> documents = new EnumMap<>(ErrorPage.class);

  /**
   * Lê todos os documentos do catálogo.
   *
   * @param reader dá o documento do build a partir do nome do arquivo, em UTF-8, e falha quando ele
   *     não está no build
   */
  public ErrorPages(Function<String, byte[]> reader) {
    for (ErrorPage page : ErrorPage.values()) {
      documents.put(page, new String(reader.apply(page.file()), StandardCharsets.UTF_8));
    }
  }

  /**
   * O documento de uma página, pronto para ser enviado.
   *
   * @param page qual delas
   * @param supportCode identificador de correlação da requisição, a única coisa dela que é escrita
   *     no documento. O alfabeto dele não tem caractere a que o HTML dê significado; ele é escapado
   *     mesmo assim, para que afrouxar esse alfabeto um dia não transforme um cabeçalho em marcação
   * @return o documento HTML, em UTF-8
   */
  public byte[] document(ErrorPage page, String supportCode) {
    return documents
        .get(page)
        .replace(SUPPORT_CODE_MARK, HtmlUtils.htmlEscape(supportCode, "UTF-8"))
        .getBytes(StandardCharsets.UTF_8);
  }
}
