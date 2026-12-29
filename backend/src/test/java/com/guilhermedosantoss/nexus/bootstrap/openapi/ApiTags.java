package com.guilhermedosantoss.nexus.bootstrap.openapi;

import io.swagger.v3.oas.models.tags.Tag;
import java.util.List;

/**
 * The groups of the contract (API-03), in reading order: who the person is, then the organization,
 * its people, its work, its plan and what it pays, and last the integration API for partner systems
 * ({@code API-07}). Each {@code *API} method names one of these with {@code @Tag}; the contract
 * test fails on an operation without a tag or with a tag not listed here.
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
