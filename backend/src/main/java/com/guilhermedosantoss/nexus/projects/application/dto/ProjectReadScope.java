package com.guilhermedosantoss.nexus.projects.application.dto;

/**
 * Quais projetos da organização um membro pode ler, como a matriz de permissões decidiu ({@code
 * PROJECT_READ}, N4). O caso de uso o deduz da matriz; o adaptador de persistência só o traduz num
 * predicado da mesma consulta que pagina, então a página é cortada de projetos que podem ser lidos
 * e nunca filtrada depois.
 */
public enum ProjectReadScope {

  /** Todos os projetos da organização: a matriz permite a leitura sem fato nenhum. */
  ORGANIZATION,

  /** Só os projetos de que o membro participa: a matriz permite a leitura só com esse fato. */
  ASSIGNED
}
