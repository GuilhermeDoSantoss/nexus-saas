package com.guilhermedosantoss.nexus.bootstrap.openapi;

import io.swagger.v3.oas.models.tags.Tag;
import java.util.List;

/**
 * Os grupos do contrato (API-03), em ordem de leitura: quem a pessoa é, depois a organização, as
 * pessoas dela, o trabalho, o plano e o que ela paga, e por último a API de integração para
 * sistemas parceiros ({@code API-07}). Cada método {@code *API} nomeia um deles com {@code @Tag}; o
 * teste do contrato falha com uma operação sem grupo ou com um que não está listado aqui.
 */
final class ApiTags {

  static final String SESSION = "Sessão";
  static final String ORGANIZATIONS = "Organizações";
  static final String MEMBERS = "Membros";
  static final String INVITATIONS = "Convites";
  static final String PROJECTS = "Projetos";
  static final String PARTICIPANTS = "Participantes";
  static final String TASKS = "Tarefas";
  static final String PLAN = "Plano e consumo";
  static final String PAYMENTS = "Pagamentos";
  static final String AUDIT = "Auditoria";
  static final String INTEGRATION = "Integração";

  static final List<Tag> ALL =
      List.of(
          tag(
              SESSION,
              "Quem está conectado. O login e o logout são do BFF (ver a descrição geral)."),
          tag(
              ORGANIZATIONS,
              "Criação idempotente, organizações da pessoa, leitura, nome e resumo."),
          tag(MEMBERS, "Administração de membros e visão de colaboração."),
          tag(INVITATIONS, "Convites por e-mail, revogação e aceite pelo destinatário verificado."),
          tag(
              PROJECTS,
              "Projetos dentro da quota do plano: criar, listar, ler, alterar, arquivar."),
          tag(PARTICIPANTS, "Quem participa de cada projeto."),
          tag(TASKS, "Tarefas, máquina de estados, responsável e prazo."),
          tag(PLAN, "Plano vigente, limites e consumo, sem dado financeiro."),
          tag(PAYMENTS, "Contratação do PRO e situação de cada cobrança, só para OWNER."),
          tag(AUDIT, "Trilha de auditoria da organização, só para OWNER e ADMIN."),
          tag(
              INTEGRATION,
              "API de integração (`/api/v1`) para sistemas parceiros: leitura de projetos e"
                  + " tarefas da organização vinculada ao client, por token de Client"
                  + " Credentials."));

  private ApiTags() {}

  private static Tag tag(String name, String description) {
    return new Tag().name(name).description(description);
  }
}
