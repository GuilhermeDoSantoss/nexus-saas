package com.guilhermedosantoss.nexus.bootstrap.web;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Onde está a interface construída.
 *
 * <p>A interface é construída pelo projeto do frontend e entregue ao lado da aplicação, não dentro
 * do arquivo dela: a imagem do contêiner copia a saída do build para um diretório e o nomeia aqui.
 * A configuração não tem padrão, como todo valor desta aplicação que depende da implantação: a que
 * não diz onde estão as páginas falha ao subir, em vez de subir sem elas.
 *
 * @param root localização da saída do build, como uma localização de recurso do Spring terminada em
 *     barra: {@code file:/application/web/} na imagem, {@code file:../frontend/dist/} quando a
 *     aplicação roda na máquina, {@code classpath:/web-fixture/} nos testes
 */
@ConfigurationProperties("nexus.web")
record WebFrontendSettings(String root) {

  WebFrontendSettings {
    if (root == null || root.isBlank()) {
      throw new IllegalArgumentException("nexus.web.root must be set");
    }
    // Um esquema explícito: sem ele, o valor seria resolvido contra o contexto do servlet, e um
    // erro de digitação apontaria para nada, em silêncio.
    if (!root.startsWith("file:") && !root.startsWith("classpath:")) {
      throw new IllegalArgumentException("nexus.web.root must start with file: or classpath:");
    }
    // O Spring só resolve "raiz + nome" quando a localização é um diretório, isto é, termina em
    // barra; sem ela, o último segmento do caminho seria trocado, e não estendido.
    if (!root.endsWith("/")) {
      throw new IllegalArgumentException("nexus.web.root must end with a slash");
    }
  }
}
