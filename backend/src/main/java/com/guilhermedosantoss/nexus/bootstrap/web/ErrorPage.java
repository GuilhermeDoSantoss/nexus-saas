package com.guilhermedosantoss.nexus.bootstrap.web;

/**
 * Os documentos que uma pessoa vê quando um endereço aberto no navegador não pode ser respondido,
 * num catálogo fechado. Eles não têm endereço próprio: são o corpo de uma recusa, nunca uma página
 * que alguém possa abrir, e por isso não fazem parte de {@link StaticPage}.
 *
 * <p>São poucos e gerais de propósito. As cadeias de segurança recusam sem dizer por quê (um
 * endereço desconhecido e um protegido recebem a mesma resposta), e um documento por motivo
 * desfaria isso. Cada um diz o que a pessoa pode fazer em seguida, a única diferença que lhe
 * importa.
 *
 * <p>Não levam script nem nada da requisição além do identificador de correlação, que a pessoa
 * informa ao suporte e que localiza a ocorrência no log ({@link ErrorPages}). O endereço, os
 * parâmetros e o motivo da recusa nunca são escritos neles.
 */
public enum ErrorPage {

  /**
   * O endereço não leva a nada que esta pessoa possa abrir. Oferece o caminho de volta ao produto.
   */
  NOT_FOUND("not-found.html"),

  /** Uma entrada que não terminou, ou uma sessão que acabou. Oferece entrar de novo. */
  SIGN_IN_FAILED("sign-in-failed.html"),

  /**
   * A aplicação não pode responder agora: excesso de requisições, uma dependência fora do ar, um
   * defeito.
   */
  UNAVAILABLE("unavailable.html");

  private final String file;

  ErrorPage(String file) {
    this.file = file;
  }

  /**
   * Nome do documento do build, relativo à raiz da interface construída.
   *
   * @return o nome do arquivo
   */
  String file() {
    return file;
  }
}
