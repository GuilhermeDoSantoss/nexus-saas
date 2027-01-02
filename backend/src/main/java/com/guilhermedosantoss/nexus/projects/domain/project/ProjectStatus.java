package com.guilhermedosantoss.nexus.projects.domain.project;

/**
 * O ciclo de vida de um projeto (DOMAIN_RULES, seção 1). Só {@link #ACTIVE} conta na quota do
 * plano. Um projeto é criado ativo; o arquivamento (PRJ-04) é o único caminho para {@link
 * #ARCHIVED}, e nada leva de volta no escopo proposto.
 */
public enum ProjectStatus {
  ACTIVE,
  ARCHIVED
}
