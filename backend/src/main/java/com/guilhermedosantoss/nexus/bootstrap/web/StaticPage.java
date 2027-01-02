package com.guilhermedosantoss.nexus.bootstrap.web;

/**
 * As páginas da interface, como um catálogo fechado: o endereço que o navegador pede e o documento
 * do build que o responde.
 *
 * <p>Só o que está listado aqui é servido como página. A interface é um conjunto de documentos HTML
 * construídos pelo projeto do frontend (ADR-010, um documento por tela), e esta aplicação os
 * entrega na própria origem: a API do navegador, o cookie de sessão e as páginas nunca envolvem um
 * segundo site. Uma lista fechada, em vez de "todo arquivo de um diretório", mantém explícita a
 * superfície pública da aplicação: um arquivo que entre no build por engano não é alcançável, e
 * acrescentar uma tela é uma mudança revisada aqui, na cadeia de segurança que lê este catálogo e
 * no build do frontend ({@code frontend/vite.config.js} lista os mesmos documentos).
 *
 * <p>Os documentos são os mesmos para todo visitante e não têm dado nenhum: o que uma pessoa
 * autenticada vê é buscado pela página na API do navegador, que exige a sessão. É por isso que as
 * páginas em si não precisam de autenticação.
 */
public enum StaticPage {

  /** Entrada pública do produto: o que ele é e por onde se entra. */
  ENTRY("/", "index.html"),

  /**
   * Início de uma pessoa autenticada, e onde um login bem-sucedido chega. A página lê a que a
   * pessoa pertence e leva o navegador à tela que serve: o formulário de criação para quem não tem
   * organização, a organização de quem tem exatamente uma, e a lista nos outros casos.
   */
  HOME("/home", "home.html"),

  /** As organizações da pessoa autenticada: onde uma é escolhida e outra pode ser criada. */
  ORGANIZATIONS("/organizations", "organizations.html"),

  /** Formulário que cria uma organização; a primeira tela de quem não pertence a nenhuma. */
  NEW_ORGANIZATION("/new-organization", "new-organization.html"),

  /**
   * Uma organização. Qual delas é dito na consulta do endereço ({@code ?organization=<id>}), que
   * esta aplicação ignora ao servir o documento: a página a lê e pergunta à API do navegador, e a
   * API a resolve contra a membership ativa da pessoa a cada requisição. Um identificador digitado
   * à mão, portanto, não revela nada; só muda qual requisição é recusada.
   */
  ORGANIZATION_OVERVIEW("/overview", "overview.html"),

  /**
   * Os projetos de uma organização, nomeada na consulta como na visão geral. O documento é público
   * e vazio: quais projetos uma pessoa recebe (todos para um proprietário ou administrador, os de
   * que participa para os outros papéis) e quem pode criar um são decididos pela API do navegador a
   * cada requisição, assim como o limite do plano contra o qual uma criação é conferida.
   */
  ORGANIZATION_PROJECTS("/projects", "projects.html"),

  /**
   * Um projeto. A organização e o projeto são nomeados na consulta ({@code
   * ?organization=<id>&project=<id>}), ignorada quando o documento é servido. A API do navegador
   * responde com a mesma recusa a um projeto que não existe, a um de outra organização e a um de
   * que a pessoa não participa: um identificador digitado à mão nem revela se um projeto existe.
   */
  PROJECT("/project", "project.html"),

  /**
   * Os membros e os convites de uma organização, nomeada na consulta como na visão geral. O
   * documento é público e vazio pelo mesmo motivo: quem pode ler a lista, mudar um papel, remover
   * alguém ou convidar é decidido pela API do navegador a cada requisição, contra a membership
   * ativa e a matriz de permissões. Servir a página a quem tem um papel que não lê membros não
   * revela nada; a página só mostra a recusa.
   */
  ORGANIZATION_MEMBERS("/members", "members.html"),

  /**
   * O plano em vigor e o consumo de uma organização, nomeada na consulta como na visão geral, ao
   * lado do que cada plano oferece. O documento é público e não diz nada sobre uma organização: o
   * que o script dele escreve sem perguntar à aplicação é a oferta de cada plano, que também é
   * pública. O plano, o período e o consumo são respondidos pela API do navegador aos membros
   * ativos, e nada aqui contrata um plano: um período pago só começa em um pagamento confirmado, o
   * que a aplicação decide.
   */
  ORGANIZATION_PLAN("/plan", "plan.html"),

  /**
   * A contratação do PRO por uma organização, nomeada na consulta como na visão geral. O documento
   * é público e vazio, e o endereço nunca traz o pagamento, o documento nem o cartão de ninguém: os
   * meios, a cobrança e o resultado vêm da API do navegador, que só os responde a um proprietário.
   * É a única página que pode carregar um script de fora, e só quando o provedor em uso pede um
   * cartão ({@link PageResponseHeaders#CHECKOUT_CONTENT_SECURITY_POLICY}).
   */
  CHECKOUT("/checkout", "checkout.html"),

  /**
   * A trilha de auditoria de uma organização, nomeada na consulta como na visão geral, junto com os
   * filtros em uso. O documento é público e vazio: a API do navegador só responde a trilha a um
   * proprietário ou administrador, julgado pela membership ativa em cada requisição, e valida cada
   * filtro de novo. Nada do que a consulta traz é lido aqui, então ela não seleciona nem revela um
   * evento.
   */
  ORGANIZATION_AUDIT("/audit", "audit.html"),

  /**
   * As configurações de uma organização, nomeada na consulta como na visão geral: os dados dela e a
   * mudança do nome. O documento é público e vazio; a API do navegador só aceita a mudança de um
   * proprietário, sobre a versão da organização que essa pessoa viu.
   */
  ORGANIZATION_SETTINGS("/settings", "settings.html"),

  /**
   * Aceite de um convite. O token do convite viaja no fragmento do endereço ({@code #token=...}),
   * que um navegador nunca envia a um servidor: ele não chega a nenhum log de acesso, trace nem
   * {@code Referer}, e só vem no corpo da requisição que o aceita.
   */
  INVITATION("/invitation", "invitation.html");

  /**
   * Scripts, folhas de estilo, fontes e imagens que as páginas carregam. O build dá a cada arquivo
   * um nome com o hash do conteúdo, então um arquivo nunca muda sob o mesmo nome.
   */
  public static final String ASSETS_PATH_PATTERN = "/assets/**";

  /** Diretório desses arquivos dentro da interface construída. */
  static final String ASSETS_DIRECTORY = "assets/";

  private final String path;
  private final String file;

  StaticPage(String path, String file) {
    this.path = path;
    this.file = file;
  }

  /**
   * Endereço da página, comparado por inteiro: sem barra no fim e sem extensão de arquivo.
   *
   * @return o caminho da requisição
   */
  public String path() {
    return path;
  }

  /**
   * Nome do documento construído, a partir da raiz da interface construída.
   *
   * @return o nome do arquivo
   */
  String file() {
    return file;
  }
}
