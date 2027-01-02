package com.guilhermedosantoss.nexus.bootstrap.web;

import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;

/**
 * Cabeçalhos de segurança das páginas e dos arquivos que elas carregam, no que diferem dos das
 * respostas JSON ({@link ApiResponseHeaders}).
 */
public final class PageResponseHeaders {

  /**
   * O que uma página pode carregar e fazer. Tudo o que não está listado é recusado ({@code
   * default-src 'none'}):
   *
   * <ul>
   *   <li>{@code script-src 'self'}: scripts são arquivos desta origem. Nenhum script na própria
   *       página, nenhum {@code eval}, nenhum outro site: uma marcação injetada não consegue
   *       executar;
   *   <li>{@code style-src 'self'}: o mesmo para folhas de estilo; nenhum atributo {@code style};
   *   <li>{@code img-src 'self' data:}: {@code data:} é para as imagens pequenas que a biblioteca
   *       de componentes embute na folha de estilo dela (seta de seleção, marca de conferido, botão
   *       de fechar). Uma imagem não executa script;
   *   <li>{@code font-src 'self'}: a fonte vai junto com a aplicação;
   *   <li>{@code connect-src 'self'}: uma página só fala com este backend;
   *   <li>{@code frame-ancestors 'none'}: uma página não pode ser posta em um quadro
   *       (clickjacking);
   *   <li>{@code base-uri 'none'}: nenhum elemento {@code <base>} redireciona endereços relativos;
   *   <li>{@code form-action 'none'}: nenhum formulário navega. Eles são enviados por script, então
   *       o que a pessoa digitou nunca acaba em um endereço, no histórico nem em um log.
   * </ul>
   *
   * <p>Nenhum {@code unsafe-inline}, nenhum {@code unsafe-eval}, nenhum curinga e nenhuma outra
   * origem. A única página que precisa de mais tem uma política própria ({@link
   * #CHECKOUT_CONTENT_SECURITY_POLICY}); esta nunca é alargada ({@code GOV-20}).
   *
   * <p>O servidor de desenvolvimento do frontend envia o mesmo texto ({@code
   * frontend/content-security-policy.js}), e as páginas são escritas e testadas sob ele; {@code
   * PageContentSecurityPolicyTest} reprova o build quando os dois diferem.
   */
  public static final String CONTENT_SECURITY_POLICY = policyWithScriptsOf("'self'");

  /**
   * A política da página de contratação quando o provedor em uso pede um cartão ({@code WEB-09},
   * ADR-007, seção 11): a de toda página, mais <b>um arquivo</b>, a biblioteca com que o PagBank
   * cifra o cartão no navegador.
   *
   * <p>É o arquivo, e não o servidor: o que mais estiver publicado naquele endereço continua
   * recusado. E é só para executar: a biblioteca cifra sem falar com ninguém, então a página ainda
   * não pode enviar nada para fora desta origem. A confirmação do banco, no cartão de débito,
   * precisa de mais ({@link #CHECKOUT_OBSERVATION_POLICY}).
   */
  public static final String CHECKOUT_CONTENT_SECURITY_POLICY =
      policyWithScriptsOf(
          "'self' https://assets.pagseguro.com.br/checkout-sdk-js/rc/dist/browser/pagseguro.min.js");

  /**
   * O que se impõe à página de contratação enquanto as origens da confirmação do banco são
   * <b>observadas</b> ({@code PAY-09}, ADR-007, seção 11). Só vale com o débito ligado, e o débito
   * só liga contra o ambiente de testes do provedor.
   *
   * <p>A confirmação abre quadros, scripts e envios do banco emissor, em endereços que nenhum
   * documento lista. Impor {@link #CHECKOUT_CONTENT_SECURITY_POLICY} a impediria de acontecer, e
   * ninguém saberia quais são. Por isso ela vai em modo somente-relatório, em que o navegador
   * escreve no console cada origem que teria recusado, e aqui fica o que a confirmação não tem
   * motivo para precisar.
   *
   * <p>Não é uma política para clientes. O que for observado decide a {@code GOV-22}: ou as origens
   * cabem em uma lista, e a política volta a ser imposta com elas, ou a saída é outra decisão.
   */
  public static final String CHECKOUT_OBSERVATION_POLICY =
      "object-src 'none'; frame-ancestors 'none'; base-uri 'none'";

  /** Tipo de mídia de todo documento da interface, declarado com a codificação. */
  public static final MediaType CONTENT_TYPE =
      new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

  private PageResponseHeaders() {}

  private static String policyWithScriptsOf(String sources) {
    return "default-src 'none'; script-src "
        + sources
        + "; style-src 'self'; img-src 'self' data:; font-src 'self'; connect-src 'self'; "
        + "frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
  }
}
