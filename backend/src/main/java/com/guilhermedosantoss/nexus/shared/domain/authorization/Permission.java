package com.guilhermedosantoss.nexus.shared.domain.authorization;

/**
 * Uma ação que um membro pode pedir dentro da organização do seu contexto de tenant ({@code
 * ACC-01}).
 *
 * <p>O catálogo é fechado e explícito. Toda constante é classificada para todo papel pela matriz de
 * permissões do módulo {@code access}; uma acrescentada aqui sem classificação faz a aplicação
 * falhar na subida e o build falhar nos testes da matriz, então uma ação nova nunca é concedida por
 * omissão. Nada é comparado como texto: quem chama nomeia uma constante.
 *
 * <p>As permissões dizem o que um papel pode fazer em geral. Várias delas só são concedidas a
 * alguns papéis sob uma condição do recurso (um projeto de que o membro participa, uma tarefa de
 * que ele é responsável, um alvo que não é OWNER); o caso de uso informa os fatos que conferiu com
 * {@link ResourceFacts}, e a matriz avalia a condição. Invariantes de negócio que dependem de
 * outras linhas do banco, como "nunca remover o último OWNER", não são permissões: quem as impõe é
 * o caso de uso que altera as memberships, dentro da transação dele.
 */
public enum Permission {

  // Organização, plano e pagamentos

  /**
   * Ler os dados básicos da organização: identificador, nome, slug e status, a mesma projeção que
   * todo membro já recebe na lista das próprias organizações (UC-ORG-02). Nada administrativo ou
   * financeiro.
   */
  ORGANIZATION_READ,

  /** Alterar as configurações que a organização pode alterar (o nome de exibição). */
  ORGANIZATION_UPDATE_SETTINGS,

  /**
   * Ler as informações operacionais do plano: plano atual, limite de projetos ativos, projetos
   * usados e disponíveis. Nunca pagamentos, referências do provedor ou dados do pagador, que são
   * {@link #PAYMENT_READ}.
   */
  PLAN_READ_USAGE,

  /** Contratar o plano PRO, o que cria um pagamento. */
  PLAN_SUBSCRIBE,

  /** Ler os pagamentos e o histórico deles. */
  PAYMENT_READ,

  /** Ler a trilha de auditoria da organização. */
  AUDIT_READ,

  // Membros e convites

  /**
   * Listar os membros com papel e situação da membership, a visão de quem administra o trabalho.
   * Não é permissão para administrá-los.
   */
  MEMBER_LIST,

  /**
   * Listar os colaboradores da organização na visão restrita de colaboração: só identificador
   * público e nome de exibição, nunca e-mail, emissor, subject ou dado administrativo.
   */
  MEMBER_LIST_COLLABORATORS,

  /**
   * Listar os convites da organização, pendentes ou não, inclusive os de OWNER (GOV-29): endereço,
   * papel, situação, validade e quem convidou. Nunca o token nem o hash dele.
   */
  INVITATION_LIST,

  /** Convidar uma pessoa com um papel. Fatos: o papel do convite. */
  INVITATION_CREATE,

  /** Revogar um convite pendente. Fatos: o papel do convite. */
  INVITATION_REVOKE,

  /** Trocar o papel de um membro. Fatos: o papel atual do membro e o novo. */
  MEMBER_CHANGE_ROLE,

  /** Remover um membro. Fatos: o papel atual do membro. */
  MEMBER_REMOVE,

  // Projetos

  /** Criar um projeto. */
  PROJECT_CREATE,

  /** Listar e ler projetos. Fatos: se o membro participa do projeto. */
  PROJECT_READ,

  /** Alterar um projeto. Fatos: se o membro participa do projeto. */
  PROJECT_UPDATE,

  /** Arquivar um projeto. Fatos: se o membro participa do projeto. */
  PROJECT_ARCHIVE,

  /** Incluir ou remover participantes de um projeto. Fatos: se o membro participa dele. */
  PROJECT_MANAGE_MEMBERS,

  /** Ler o histórico de um projeto. Fatos: se o membro participa dele. */
  PROJECT_READ_HISTORY,

  // Tarefas

  /** Listar e ler tarefas. Fatos: se o membro participa do projeto da tarefa. */
  TASK_READ,

  /** Criar uma tarefa. Fatos: se o membro participa do projeto. */
  TASK_CREATE,

  /** Alterar qualquer campo de uma tarefa. Fatos: se o membro participa do projeto. */
  TASK_UPDATE,

  /** Definir ou trocar o responsável por uma tarefa. Fatos: a participação no projeto. */
  TASK_ASSIGN,

  /**
   * Mudar a situação de uma tarefa, que é o progresso dela (GOV-05), e nada mais. Fatos: a
   * participação no projeto e se o membro é o responsável pela tarefa.
   */
  TASK_UPDATE_PROGRESS,

  /**
   * Ser o responsável por uma tarefa (TSK-03). Não é uma ação que o membro pede: o caso de uso que
   * atribui uma tarefa, ou reabre uma, pergunta isto sobre o papel do responsável, então quem pode
   * ter tarefas é decidido por esta matriz, como todo o resto. Fatos: se o responsável participa do
   * projeto da tarefa. Um VIEWER lê e nunca tem uma tarefa: jamais poderia movê-la.
   */
  TASK_HOLD_ASSIGNMENT
}
