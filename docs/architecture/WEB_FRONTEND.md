# Interface web

> **Summary (EN):** How the web interface is built, served and tested. A multi-page application in
> plain HTML, CSS and JavaScript modules, built with Vite and served by the backend on the same
> origin as the API, under a content security policy that allows no inline script and no
> third-party origin. `WEB-01` delivered the foundation: the build, the design tokens and the
> initial design system, the entry page, the start page of a signed-in person, the delivery of the
> pages by the application and the pipeline. `WEB-02` delivered what every screen will stand on:
> the HTTP client (CSRF, Problem Details, time limit, cancellation, versions, idempotency keys,
> cursor pagination, organization scope, session recovery) and the shared components that use it
> (form, error state, pagination, session notice). `WEB-03` delivered the landing page at `/`: a
> static document, complete without scripts, that states only what the backend already enforces
> and shows screens of the product itself, filled with example data. `WEB-04` delivered the first product
> screens: the start router, the list of the person's organizations, the creation form, the page
> of one organization and the acceptance of an invitation, with a header that names the
> organization on screen and switches to another. The organization is part of the address, so two
> tabs work on two organizations without interfering. `WEB-06` delivered the members and
> invitations screen: the list of members with the role of each one, role change and removal with
> their consequences said before the confirmation, and invitations whose link is shown once and
> kept nowhere. The first part of `WEB-07` delivered the projects screens: the list with the usage
> of the plan, creation, and the page of a project with edition, archiving and participants. An
> edition that finds the project changed by someone else keeps what was typed, shows the current
> version and is never sent again by the page. The second part of `WEB-07` added the tasks to the page
> of a project: a board and an equivalent list, filters kept in the address, creation, edition and the
> changes of state the life cycle allows, by button, dialog or drag. `WEB-05` turned the page of an
> organization into its dashboard: numbers counted by the backend over what each role may read, the
> progress of the tasks, the usage of the plan, the latest activity for owners and administrators,
> shortcuts and the first steps of a new organization. `WEB-08` delivered the page of the plan: the
> plan in force and its period, the usage of its limit, FREE and PRO side by side, and who contracts
> PRO. `WEB-10` delivered the audit trail, with its
> filters and the history of one item, and the settings of an organization, where the owner changes
> its name. Its second part gave a page to the three moments in which the person had nowhere to go: a
> sign-in that failed, an address that does not exist and an application that cannot answer. `WEB-09`
> delivered the checkout: one page where the owner contracts PRO with Pix or credit card and follows
> the charge until the backend confirms it with the provider, picking it up again after a reload, and
> the history of payments on the page of the plan. No real money moves in this version, and the page
> says so before any field.

Decisão: [ADR-010](../adr/ADR-010-framework-free-frontend.md). Regras de código:
[`guidelines_frontend.md`](../../.junie/guidelines_frontend.md). Sessão e login:
[sessão do navegador](../security/BROWSER_SESSION.md). Cadeias HTTP:
[cadeias de segurança](../security/HTTP_SECURITY_CHAINS.md).

## 1. O que existe hoje

| Endereço | Arquivo | O que faz | Quem vê |
|---|---|---|---|
| `/` | `frontend/index.html` | Landing page (seção 3.1): apresenta o produto em seis blocos (apresentação, recursos, colaboração, segurança, planos e perguntas), completa sem JavaScript, e inicia o login no backend. Se o navegador já tem sessão, os botões levam ao início | Qualquer visitante |
| `/home` | `frontend/home.html` | Início de quem entrou. Não mostra dado próprio: lê a sessão e as organizações e leva a pessoa à tela que cabe a ela (seção 3.2). Sem sessão, volta à entrada | Pessoa autenticada (o documento é público e vazio; os dados vêm da API) |
| `/organizations` | `frontend/organizations.html` | As organizações da pessoa, com o papel dela e a situação de cada uma. Escolher uma é seguir um link | Idem |
| `/new-organization` | `frontend/new-organization.html` | Criação de uma organização: a primeira tela de quem ainda não participa de nenhuma e o caminho para mais uma | Idem |
| `/overview?organization=<id>` | `frontend/overview.html` | Dashboard de uma organização (seção 3.6): projetos ativos, tarefas pendentes, atrasadas e o andamento delas, membros, uso do plano, atividades recentes para quem pode lê-las, atalhos e, numa organização nova, os primeiros passos; e ainda nome, identificador, situação e o papel da pessoa. Organização suspensa e organização que não é da pessoa têm estado próprio | Idem; quem não participa da organização recebe "não encontrada" |
| `/members?organization=<id>` | `frontend/members.html` | Membros e convites de uma organização (seção 3.3): quem participa e com que papel, alteração de papel, remoção, criação de convite com o link mostrado uma única vez, lista de convites e revogação | Idem; o que a página oferece segue o papel da pessoa, e quem decide cada pedido é a API |
| `/projects?organization=<id>` | `frontend/projects.html` | Projetos de uma organização (seção 3.4): a lista, com a situação de cada um, o uso do plano (quantos projetos ativos de quantos o plano permite) e a criação | Idem; proprietário e administrador veem todos os projetos, os demais papéis só aqueles de que participam |
| `/plan?organization=<id>` | `frontend/plan.html` | Plano e consumo de uma organização (seção 3.7): o plano em vigor e até quando, o limite, o que está em uso e as vagas, FREE e PRO lado a lado e quem contrata o PRO; para o proprietário, o caminho até a contratação e o histórico de pagamentos | Idem; todos os papéis leem, e só o proprietário vê o que é financeiro |
| `/checkout?organization=<id>` | `frontend/checkout.html` | Contratação do PRO (seção 3.11): o resumo, o meio de pagamento, o envio e o acompanhamento da cobrança até o desfecho, retomado de onde estava em qualquer visita | Idem; só o proprietário contrata. Os demais papéis leem de quem é a página |
| `/audit?organization=<id>` | `frontend/audit.html` | O histórico de auditoria de uma organização (seção 3.8): quem fez o quê, em qual item e quando, com filtros por recurso, ação e período, e o histórico de um item. Só leitura | Idem; proprietário e administrador. Os demais papéis leem de quem é a página |
| `/settings?organization=<id>` | `frontend/settings.html` | Os dados que identificam uma organização e a alteração do nome (seção 3.9) | Idem; proprietário e administrador. Só o proprietário altera |
| `/project?organization=<id>&project=<id>` | `frontend/project.html` | Um projeto (seção 3.4): dados, edição, arquivamento, participantes e histórico; e as suas tarefas (seção 3.5), em quadro ou em lista, com filtros, criação, edição e mudança de situação. Uma edição que encontra o projeto ou a tarefa alterados por outra pessoa mantém o que foi digitado e mostra a versão atual | Idem; projeto inexistente, de outra organização ou que o papel não lê recebe o mesmo "não encontramos este projeto" |
| `/invitation#token=<token>` | `frontend/invitation.html` | Aceite de um convite recebido por link | Qualquer pessoa abre; só aceita quem entrou com o e-mail convidado e confirmado |
| Sem endereço próprio | `frontend/not-found.html`, `sign-in-failed.html` e `unavailable.html` | O corpo de uma recusa (seção 3.10): endereço que não existe, login que não terminou e aplicação que não pode atender agora, cada um com o próximo passo | Quem abriu o endereço no navegador |
| `/styleguide.html` | `frontend/styleguide.html` | Referência do Design System, com cada componente e seus estados | Só o servidor de desenvolvimento; não entra no build nem na imagem |

Quem entra hoje cria uma organização, alterna entre as de que participa, aceita um convite
recebido por link (seção 3.2), acompanha o andamento do trabalho no dashboard (seção 3.6), convida
pessoas, administra os membros (seção 3.3), conduz projetos (seção 3.4) e as suas tarefas (seção 3.5),
consulta o plano e o consumo (seção 3.7) e, como proprietário ou administrador, a auditoria (seção 3.8) e
as configurações (seção 3.9). O proprietário contrata o PRO e acompanha os pagamentos (seção 3.11), em
ambiente de testes.

<table>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-entry-page.light.png" alt="Primeira tela da landing page do Nexus em 1440 px, servida pela aplicação: cabeçalho com a marca, os links Recursos, Colaboração, Segurança, Planos e Perguntas e o botão Entrar; logo abaixo, a faixa 'Ambiente de demonstração', que diz que nenhum dinheiro real é cobrado nesta versão, que a contratação do PRO usa um provedor de pagamento de testes e que os dados devem ser fictícios; título 'Projetos e tarefas da sua empresa em um só lugar', botões Entrar e Conhecer os recursos e a nota de que toda organização começa no plano FREE, com até 5 projetos ativos. Abaixo, o dashboard de uma organização de exemplo no computador e a lista de projetos dela no telefone."><br><sub>Landing page: o que o visitante vê ao abrir.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-organization-creation.light.png" alt="Formulário de primeiro acesso em 1440 px, depois do login pelo Keycloak: cabeçalho com a marca, o seletor 'Organizações' e o menu da conta com o nome da pessoa sintética; título 'Crie sua organização' com as boas-vindas; campo 'Nome da organização' preenchido com Agência Lume Digital; campo 'Identificador' com agencia-lume-digital, derivado do nome, e a ajuda de que ele é único na plataforma e não pode ser alterado depois; botão 'Criar organização'; quadro 'O que acontece ao criar': a pessoa passa a ser a proprietária, a organização começa no plano FREE com até 5 projetos ativos, e a criação fica na trilha de auditoria."><br><sub>Primeiro acesso: quem não participa de nenhuma organização chega direto ao formulário.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-dashboard.light.png" alt="Dashboard da Agência Lume Digital em 1440 px, visto pela proprietária: navegação da organização com 'Visão geral', marcada, 'Projetos', 'Membros', 'Plano', 'Auditoria' e 'Configurações', o nome da organização e os botões 'Convidar pessoa' e 'Novo projeto'. Quatro números em um cartão: 5 projetos ativos, mais 1 arquivado; 7 tarefas pendentes, a fazer, em andamento ou bloqueadas; 1 tarefa atrasada, com um sinal de atenção; 3 membros ativos. Em 'Andamento das tarefas', '2 de 9 tarefas concluídas', uma barra dividida em quatro partes e a lista com os números: 2 concluídas, 1 bloqueada, 2 em andamento e 4 a fazer; a nota diz que 1 tarefa cancelada fica fora da conta. Em 'Atividades recentes', os oito últimos eventos, como 'Você concluiu uma tarefa' e 'Carla Synthetic editou uma tarefa', com data e hora, e o link 'Ver o histórico completo'. Ao lado, o uso do plano FREE, 5 de 5 projetos ativos, com o que libera uma vaga e o link 'Ver plano e consumo'; o papel Proprietário; e os dados da organização, com a situação Ativa."><br><sub>Dashboard da organização, como a proprietária vê (seção 3.6).</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-dashboard-member-view.light.png" alt="O mesmo dashboard visto por Bruno Synthetic, que é Membro, em 1440 px: o texto sob o nome diz 'O andamento dos projetos de que você participa nesta organização.', a navegação tem 'Visão geral', 'Projetos' e 'Plano', sem 'Membros', e o único botão é 'Ver seus projetos'. Os números cobrem só os projetos dele: 2 projetos ativos, com a nota 'De que você participa', 5 tarefas pendentes, nenhuma atrasada, e 3 membros ativos na organização. O andamento mostra 1 de 6 tarefas concluídas. Não há cartão de atividades recentes. O uso do plano, 5 de 5 projetos ativos, é o da organização inteira."><br><sub>O mesmo dashboard para quem é Membro: só os números dos projetos de que participa.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-organization-created.light.png" alt="Dashboard de uma organização recém-criada, em 1440 px: no lugar dos números, o cartão 'Primeiros passos', '0 de 3 feitos', com 'Crie um projeto' e o botão 'Criar projeto', 'Convide quem vai trabalhar com você' e o botão 'Convidar pessoas', e 'Escreva as primeiras tarefas'. Abaixo, em 'Atividades recentes', 'Você criou a organização' e o link 'Ver o histórico completo'. Ao lado, o uso do plano FREE, 0 de 5 projetos ativos, o papel Proprietário, os dados da organização e o aviso 'Organização criada'."><br><sub>Primeiro acesso a uma organização nova: o que fazer primeiro, no lugar de zeros.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-organization-switcher.light.png" alt="Página de uma organização em 1440 px com o seletor do cabeçalho aberto: sob 'Suas organizações', Agência Lume Digital com o papel Proprietário e a marca de atual, e Vértice Serviços Empresariais com o papel Gestor; abaixo, 'Ver todas as organizações' e 'Nova organização'. Atrás do menu, o dashboard da organização: os números, o andamento das tarefas, o começo das atividades recentes, o uso do plano e o papel da pessoa."><br><sub>Seletor de organização: trocar é seguir um link, e a organização da tela é sempre a do endereço.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-organization-suspended.light.png" alt="Página de uma organização suspensa em 1440 px: o seletor do cabeçalho mostra Vértice Serviços Empresariais. No lugar dos dados, um cartão com o sinal de pausa nas cores de atenção, o título 'Vértice Serviços Empresariais está suspensa', a explicação de que os dados estão preservados mas nada pode ser consultado ou alterado até a reativação, a de que só a equipe que opera o Nexus suspende e reativa uma organização, e o botão 'Ver suas organizações'."><br><sub>Organização suspensa: continua visível, com explicação e sem acesso aos dados.</sub></td>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-organization-overview-mobile.light.png" width="260" alt="O dashboard da Agência Lume Digital em 390 px, visto pela proprietária: o cabeçalho com o símbolo da marca e o seletor, a navegação da organização em uma fileira que rola para o lado, a faixa com o nome da organização e os botões 'Convidar pessoa' e 'Novo projeto', e os quatro números em duas colunas: 5 projetos ativos, 7 tarefas pendentes, 1 atrasada, com o sinal de atenção, e 3 membros ativos."><br><sub>O dashboard em 390 px.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-members-and-invitations.light.png" alt="Página de membros da Agência Lume Digital em 1440 px, vista pela proprietária: cabeçalho com o seletor da organização e o menu da conta; navegação da organização com 'Visão geral', 'Projetos', 'Membros', esta marcada, 'Plano', 'Auditoria' e 'Configurações'; título 'Membros', o texto 'Quem participa desta organização, com qual papel, e quem foi convidado.' e o botão 'Convidar pessoa'. No cartão 'Pessoas da organização', o filtro com Ativos e Removidos e três pessoas, cada uma com a data em que entrou, o papel e os botões 'Alterar papel' e 'Remover': Bruno Synthetic, Administrador; Ana Synthetic, com a marca 'Você', Proprietário, e 'Sair da organização' no lugar de 'Remover'; e Carla Synthetic, Gestor. No cartão 'Convites', a nota de que o Nexus não envia e-mail, de que o link aparece uma única vez e vale por 7 dias, e quatro convites para endereços sintéticos, cada um com a data de criação e quem criou: um pendente para Membro, com a data e a hora em que vence e o botão 'Revogar'; um revogado para Leitor; e dois aceitos, para Gestor e para Administrador."><br><sub>Membros e convites, como a proprietária vê (seção 3.3). <a href="../assets/screenshots/web-members-mobile.light.png">Em 390 px</a>.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-invitation-creation.light.png" alt="Diálogo 'Convidar pessoa' sobre a página de membros de Vértice Serviços Empresariais, em 1440 px: campo 'E-mail da pessoa' preenchido com um endereço sintético e a ajuda de que, para aceitar, a pessoa precisa entrar no Nexus com esse e-mail, já verificado; grupo 'Papel na organização' com os cinco papéis e a descrição de cada um, Gestor escolhido e com o anel de foco; a nota de que o Nexus não envia e-mail e de que no próximo passo o link do convite aparece uma única vez; botões 'Criar convite' e 'Cancelar'."><br><sub>Criação de convite. O passo seguinte, que mostra o link uma única vez, não é capturado: o link carrega o token.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-member-role-change.light.png" alt="Diálogo 'Alterar o papel de Carla Synthetic' sobre a página de membros, em 1440 px: grupo 'Novo papel' com os cinco papéis e a descrição de cada um, Leitor escolhido; quadro 'O que mais muda', que avisa que as tarefas abertas atribuídas a essa pessoa em projetos ativos ficam sem responsável e que voltar a outro papel depois não as devolve; botões 'Salvar papel' e 'Cancelar'."><br><sub>Alteração de papel: o que mais muda é dito antes de salvar.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-members-manager-view.light.png" alt="A página de membros da Agência Lume Digital vista por quem é Gestor, em 1440 px: o texto sob o título é 'Quem participa desta organização e com qual papel.' e não há botão 'Convidar pessoa'; o cartão 'Pessoas da organização' lista Bruno Synthetic, Administrador, Ana Synthetic, Proprietário, e Carla Synthetic, com a marca 'Você', Gestor, sem nenhum botão de alteração; o cartão 'Convites' diz que quem é proprietário ou administrador convida novas pessoas e altera papéis e que, com o papel dela, a pessoa consulta a lista de membros."><br><sub>A mesma página para quem é Gestor: só a lista de membros.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-projects-and-plan-usage.light.png" alt="Página 'Projetos' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', esta marcada, 'Membros', 'Plano', 'Auditoria' e 'Configurações'; o texto 'Todos os projetos desta organização, dos mais recentes aos mais antigos.' e o botão 'Novo projeto'. Sob 'Projetos da organização', quatro cartões, um por projeto, com nome, descrição, data de criação e situação: Portal do cliente, Campanha de lançamento e Integração com o ERP, ativos, e Site institucional 2026, arquivado. Ao lado, o cartão 'Uso do plano', com o selo 'Plano FREE', a frase '3 de 5 projetos ativos', um medidor preenchido até três quintos e a nota de que restam 2 vagas e de que projetos arquivados não contam no limite, e o link 'Ver plano e consumo'."><br><sub>Projetos de uma organização e o uso do plano. O medidor informa; quem decide se cabe mais um projeto é a API. <a href="../assets/screenshots/web-projects-mobile.light.png">Em 390 px, no limite do plano</a>.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-project-version-conflict.light.png" alt="Diálogo 'Editar projeto' sobre a página do projeto, em 1440 px, depois de um salvamento recusado porque outra pessoa alterou o projeto. No topo, o aviso 'O projeto mudou enquanto você editava', que diz que as alterações ainda não foram salvas. Abaixo, um quadro diz que outra pessoa alterou o mesmo campo, mostra o nome atual, 'Portal de autoatendimento', avisa que salvar de novo substitui a versão atual e oferece o botão 'Usar a versão atual'. O campo 'Nome' continua com o que a pessoa tinha digitado, 'Portal do cliente e de parceiros'. No fim, os botões 'Salvar alterações' e 'Cancelar'."><br><sub>Duas pessoas editaram o mesmo projeto. O que foi digitado fica, a versão atual aparece no mesmo diálogo, e só um segundo envio, feito pela pessoa, a substitui.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-project-details.light.png" alt="Página do projeto Portal do cliente em 1440 px, vista pela proprietária: o caminho de volta para os projetos da organização, o nome, a situação 'Ativo', a data de criação e os botões 'Editar' e 'Arquivar'; o cartão 'Descrição'; a seção 'Tarefas', com o botão 'Nova tarefa', o filtro por responsável, a escolha entre quadro e lista e as cinco colunas do quadro, ainda sem nenhuma tarefa; e o cartão 'Participantes', com o botão 'Adicionar participantes' e três pessoas, cada uma com a data desde que participa."><br><sub>Página de um projeto. <a href="../assets/screenshots/web-project-archived-mobile.light.png">Um projeto arquivado, em 390 px</a>: só consulta, sem nenhum botão de alteração.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-project-creation-plan-limit.light.png" alt="Diálogo 'Novo projeto' sobre a página de projetos, em 1440 px, depois de uma criação recusada: o aviso 'O plano não tem vaga para outro projeto ativo' diz que nada foi criado, que arquivar um projeto que não esteja mais em uso libera uma vaga, e que o plano PRO permite até 50 projetos ativos, e manda ver em Plano e consumo o que está em vigor e como contratar. O campo 'Nome' continua com 'Central de relatórios'. Atrás do diálogo, a lista de projetos e o cartão de uso do plano com o medidor cheio, em cor de atenção."><br><sub>O sexto projeto no plano FREE: a API recusa, e a tela diz o que libera uma vaga e quem contrata o PRO (seção 3.4).</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-project-creation.light.png" alt="Diálogo 'Novo projeto' sobre a página de projetos, em 1440 px: campo 'Nome' preenchido com Portal do cliente e com o anel de foco, campo 'Descrição (opcional)' preenchido, a ajuda de cada campo com o limite de caracteres e os botões 'Criar projeto' e 'Cancelar'. No canto, três avisos 'Projeto criado', um de cada projeto criado logo antes."><br><sub>Criação de projeto.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-project-participants-addition.light.png" alt="Diálogo 'Adicionar participantes a Portal do cliente' sobre a página do projeto, em 1440 px: a explicação de que quem participa passa a ver o projeto e, se não tiver o papel de leitor, pode receber tarefas dele; a confirmação 'Bruno Synthetic agora participa de Portal do cliente.'; a lista de pessoas ativas da organização, com o botão 'Adicionar' para Carla Synthetic e o selo 'Já participa' para Bruno Synthetic e para Ana Synthetic, com a marca 'Você'; e o botão 'Concluir'."><br><sub>Participantes: o diálogo continua aberto para adicionar várias pessoas, e cada adição é confirmada nele.</sub></td>
  </tr>
  <tr>
    <td valign="top" colspan="2"><img src="../assets/screenshots/web-project-history.light.png" alt="Fim da página do projeto em 1440 px, vista pela proprietária: o cartão 'Participantes' com três pessoas e, abaixo dele, o cartão 'Histórico', com a explicação de que vai do mais antigo ao mais recente e de que as mudanças nas tarefas não aparecem ali. Quatro registros, cada um com ícone, data e hora: 'Você criou o projeto', 'Você adicionou Bruno Synthetic ao projeto', 'Você adicionou Carla Synthetic ao projeto' e 'Carla Synthetic editou o nome ou a descrição'."><br><sub>Histórico do projeto, no fim da página dele (<a href="../assets/screenshots/web-project-history-mobile.light.png">em 390 px</a>): só para os papéis a que a API responde.</sub></td>
  </tr>
  <tr>
    <td colspan="2" valign="top" align="center"><img src="../assets/screenshots/web-plan-and-usage.light.png" width="720" alt="Página 'Plano e consumo' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', 'Membros', 'Plano', esta marcada, 'Auditoria' e 'Configurações'. No cartão 'Consumo', três números: limite do plano, 5; em uso, 5, na organização inteira; vagas disponíveis, 0, com um sinal de atenção e 'Nenhum projeto novo pode ser criado'; abaixo, o medidor cheio e o aviso de que arquivar um projeto que não esteja mais em uso libera a vaga. Ao lado, 'Plano em vigor': FREE, validade 'Sem prazo'. O cartão 'FREE e PRO' compara os dois numa tabela, com a coluna do FREE marcada 'Em vigor': até 5 e até 50 projetos ativos; sem custo e R$ 49,90; pagamento único, sem renovação automática, no PRO; sem prazo e 30 dias a partir da confirmação do pagamento; e, no fim do período, a volta ao FREE com projetos, dados e histórico preservados. Em seguida, 'Contratação do PRO' diz que o pagamento é único, de R$ 49,90, e que os 30 dias começam na confirmação, com o botão 'Contratar o PRO' e a nota de que nenhum dinheiro real é cobrado nesta versão. Por fim, o cartão 'Pagamentos', visível apenas para o Proprietário, ainda sem nenhum."><br><sub>Plano e consumo, com o FREE no limite. <a href="../assets/screenshots/web-plan-mobile.light.png">Para quem é Membro, em 390 px</a>.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-checkout-purchase.light.png" alt="Página 'Contratar o PRO' da Agência Lume Digital em 1440 px, vista pela proprietária: o caminho de volta para Plano e consumo, o título e a faixa 'Ambiente de demonstração', que diz que nenhum dinheiro se move e pede que não se informem dados verdadeiros. No cartão 'Pagamento', os meios que o provedor simulado oferece, Pix, este marcado, cartão de débito e cartão de crédito, cada um com uma frase; o campo 'CPF ou CNPJ de quem paga', vazio, com a explicação de que o Nexus não guarda o dado e um exemplo fictício para usar; o botão 'Gerar Pix de R$ 49,90'; e o aviso de que sair da página não cancela a cobrança. Ao lado, o 'Resumo': organização, plano, período de 30 dias a partir da confirmação, cobrança única e o total de R$ 49,90."><br><sub>Contratação do PRO com o provedor simulado (seção 3.11).</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-checkout-credit-card.light.png" alt="A mesma página com o cartão de crédito escolhido, em 1440 px, na aplicação configurada para o PagBank: a faixa 'Ambiente de testes do PagBank' pede que não se use um cartão verdadeiro. Os meios são Pix e cartão de crédito. Abaixo, 'Dados do cartão', com os campos vazios: número, validade, código de segurança e nome impresso; a frase de que o cartão é cifrado neste navegador e de que o Nexus não recebe nem guarda o número; o campo 'CPF ou CNPJ de quem paga'; e o botão 'Pagar R$ 49,90 com cartão de crédito'."><br><sub>Cartão de crédito, com um servidor local no lugar do PagBank. Não é homologação.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-checkout-pix.light.png" alt="A mesma página depois de gerar o Pix, em 1440 px: o cartão 'Aguardando o pagamento' diz que, neste ambiente, o resultado é definido pelo provedor de testes e que a página se atualiza sozinha. O QR Code tem a legenda 'Demonstração: não pode ser pago.'; ao lado, 'Pix Copia e Cola' com um código que começa por 'PIX SIMULADO - SEM VALOR', o botão 'Copiar código' e o prazo, com a hora e a contagem de 30 minutos. Abaixo, plano, valor, meio, data e código da cobrança, os botões 'Verificar agora' e 'Voltar a Plano e consumo', e o quadro 'Quer pagar de outra forma?', que explica por que outro meio só é liberado depois de cerca de 32 minutos."><br><sub>Pix simulado à espera do pagamento. <a href="../assets/screenshots/web-checkout-pix-mobile.light.png">Em 390 px</a>.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-checkout-confirmed.light.png" alt="A mesma página depois da confirmação, em 1440 px: o cartão 'Pagamento confirmado', com um sinal verde, diz até quando o PRO está em vigor, e o QR Code não está mais na tela. Abaixo, plano, valor de R$ 49,90, meio, data e código da cobrança, e os botões 'Ver plano e consumo' e 'Ir para projetos'."><br><sub>O desfecho, dito só depois que a API o confirma.</sub></td>
  </tr>
  <tr>
    <td colspan="2" valign="top" align="center"><img src="../assets/screenshots/web-plan-pro-and-payments.light.png" width="720" alt="Página 'Plano e consumo' depois da contratação, em 1440 px: limite de 50 projetos ativos, 5 em uso e 45 vagas; 'Plano em vigor' com PRO, as datas de início e de fim e a nota de que não há renovação automática; a tabela com a coluna do PRO marcada 'Em vigor'; o texto de que uma nova contratação só é possível depois do fim do período; e, no cartão 'Pagamentos', uma linha: PRO por 30 dias, R$ 49,90, Pix, com as datas da contratação e da confirmação e o selo 'Pago'."><br><sub>O PRO em vigor e o histórico de pagamentos.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-audit-trail.light.png" alt="Página 'Auditoria' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', 'Membros', 'Plano', 'Auditoria', esta marcada, e 'Configurações'; o texto 'O que foi feito nesta organização, por quem e quando. A aplicação não altera nem apaga nenhum registro.'. No cartão 'Histórico', a nota de que só proprietários e administradores veem, de que os nomes das pessoas são os atuais e de que projetos, tarefas e convites aparecem pelo final do identificador; os filtros 'Recurso', 'Ação', 'De' e 'Até', com os botões 'Filtrar' e 'Limpar filtros'; e os sete primeiros eventos, em uma linha do tempo: 'Você concluiu uma tarefa', 'Você mudou a situação de uma tarefa', três vezes 'Você criou uma tarefa', 'Você alterou o papel de uma pessoa, de Administrador para Membro' e 'Carla Synthetic editou uma tarefa', cada um com data, hora, de quem ou do que trata e o link para o histórico dele."><br><sub>Auditoria, com filtros por recurso, ação e período. <a href="../assets/screenshots/web-audit-project-history-mobile.light.png">O histórico de um só projeto, em 390 px</a>.</sub></td>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-organization-settings.light.png" alt="Página 'Configurações' da Agência Lume Digital em 1440 px, vista pela proprietária: na navegação da organização, 'Configurações' marcada. No cartão 'Dados da organização', o botão 'Alterar nome' e os dados: nome, identificador agencia-lume-digital, situação Ativa, papel Proprietário e o código para integrações. Ao lado, a nota 'O que pode mudar': só quem é proprietário altera o nome, e a mudança fica registrada na auditoria; o identificador não muda; e só a equipe que opera o Nexus suspende ou reativa uma organização."><br><sub>Configurações: os dados da organização. Só quem é Proprietário altera o nome.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-tasks-board.light.png" alt="Seção 'Tarefas' da página de um projeto em 1440 px, vista pela proprietária, no quadro: o botão 'Nova tarefa', o filtro 'Responsável' em 'Todos os responsáveis' e a escolha entre 'Quadro', marcado, e 'Lista'. Cinco colunas, cada uma com o número de tarefas: A fazer, 2; Em andamento, 2; Bloqueadas, 1; Concluídas, 1; Canceladas, 1. Cada cartão traz o título, o prazo, quando há, o responsável ou 'Sem responsável' e um botão com o passo mais comum: Iniciar, Concluir, Retomar ou Reabrir; a tarefa cancelada não tem botão. 'Aprovar o orçamento de mídia', em andamento e com prazo em 1 de janeiro de 2027, tem a marca 'Atrasada'. Abaixo começa o cartão 'Participantes'."><br><sub>Tarefas de um projeto em quadro. O cartão oferece o passo mais comum; as outras mudanças ficam no diálogo da tarefa, e arrastar é um extra para o mouse.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-tasks-list.light.png" alt="A mesma seção em 1440 px, na lista: os filtros 'Responsável' e 'Situação' e a escolha entre 'Quadro' e 'Lista', esta marcada. As mesmas sete tarefas, uma por linha, com o título, o prazo, quando há, o responsável ou 'Sem responsável', a situação em um selo e o mesmo botão que o cartão do quadro oferece; a cancelada não tem botão. 'Aprovar o orçamento de mídia' tem a marca 'Atrasada' ao lado do prazo."><br><sub>As mesmas tarefas em lista, com os mesmos botões. A vista e os filtros ficam no endereço: recarregar ou compartilhar o link mantém a escolha.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-task-details.light.png" alt="Diálogo de uma tarefa, 'Aprovar o orçamento de mídia', sobre o quadro, em 1440 px: situação 'Em andamento' com a marca 'Atrasada', responsável Carla Synthetic, prazo em 1 de janeiro de 2027, quando e por quem foi criada, quando foi atualizada e a frase 'Esta tarefa não tem descrição.'. Sob 'Mudar a situação', os botões 'Concluir', 'Bloquear', 'Voltar para A fazer' e 'Cancelar tarefa'; separado deles, o botão 'Editar tarefa'."><br><sub>Uma tarefa: só aparecem as mudanças que o ciclo de vida permite a partir da situação atual.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-task-creation.light.png" alt="Diálogo 'Nova tarefa' sobre a página do projeto, em 1440 px: campo 'Título' preenchido com Produzir as peças para redes sociais e com o anel de foco, campo 'Descrição (opcional)' preenchido, campo 'Responsável' com Bruno Synthetic e a ajuda de que podem receber tarefas os participantes do projeto, menos quem tem o papel de leitor, e campo 'Prazo (opcional)' com 09/01/2027 e a ajuda de que é o último dia para concluir e de que não há lembrete automático; botões 'Criar tarefa' e 'Cancelar'."><br><sub>Criação de tarefa: responsável e prazo são opcionais.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-task-version-conflict.light.png" alt="Diálogo 'Editar tarefa' sobre o quadro, em 1440 px, depois de um salvamento recusado porque outra pessoa alterou a tarefa. No topo, o aviso 'A tarefa mudou enquanto você editava', que diz que as alterações ainda não foram salvas. Abaixo, um quadro diz que outra pessoa alterou o mesmo e que o que foi escrito continua nos campos, mostra o prazo atual, 6 de janeiro de 2027, avisa que salvar de novo substitui a versão atual e oferece o botão 'Usar a versão atual'. Seguem os campos 'Título', 'Descrição' e 'Responsável'; o campo 'Prazo' começa no fim da área visível."><br><sub>Duas pessoas mudaram o prazo da mesma tarefa: o mesmo tratamento do projeto, com a versão atual no próprio diálogo.</sub></td>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-tasks-mobile.light.png" width="260" alt="Tarefas de um projeto em 390 px, vistas por Bruno Synthetic, que é Membro: o filtro 'Responsável' em 'Minhas tarefas', o filtro 'Situação', a lista marcada e a nota de que, com o papel de membro, a pessoa muda a situação das tarefas atribuídas a ela e as demais alterações ficam com quem administra o projeto. Três tarefas atribuídas a ele, uma abaixo da outra, com prazo, situação e o botão do próximo passo: Iniciar, Concluir e Reabrir. Não há botão 'Nova tarefa'."><br><sub>Quem é Membro, no telefone: as próprias tarefas, e só a situação delas para mudar.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-error-page-unavailable.light.png" alt="Página 'O Nexus não conseguiu atender agora' em 1440 px: cabeçalho só com a marca; no centro, um ícone de nuvem cortada, o título, a explicação de que o serviço está indisponível ou recebeu pedidos demais em pouco tempo e que é preciso aguardar alguns instantes e atualizar a página, o pedido de informar o código de suporte a quem administra o serviço se o problema continuar, o botão 'Ir para o início' e, abaixo, o código de suporte."><br><sub>Aplicação que não pode atender (seção 3.10).</sub></td>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-error-page-sign-in-failed-mobile.light.png" width="260" alt="Página 'Não foi possível concluir a entrada' em 390 px: cabeçalho só com a marca; o ícone de entrada, o título, as situações em que isso acontece (pedido de entrada expirado, cancelado ou já usado, sessão anterior terminada, serviço de entrada indisponível), o pedido de informar o código de suporte se o problema continuar, os botões 'Entrar novamente' e 'Ir para o início' e o código de suporte em duas linhas."><br><sub>Login que não terminou, em 390 px.</sub></td>
  </tr>
  <tr>
    <td colspan="2" valign="top" align="center"><img src="../assets/screenshots/web-error-page-not-found.light.png" width="720" alt="Página 'Página não encontrada' em 1440 px: cabeçalho só com a marca; no centro, um ícone de lupa com um x, o título, o texto de que o endereço não existe ou não pode ser aberto, com a sugestão de conferir se está completo, e o botão 'Ir para o início'."><br><sub>Endereço que não existe, para quem não tem sessão.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-invitation-acceptance-mobile.light.png" width="260" alt="Aceite de convite em 390 px, para quem já tem sessão: título 'Aceitar convite'; o texto diz com que conta a pessoa entrou e que, ao aceitar, ela passa a participar da organização que enviou o convite, com o papel definido por quem convidou; a nota diz que o convite vale para o e-mail que o recebeu e só pode ser usado uma vez; botões 'Aceitar convite' e 'Agora não'."><br><sub>Convite aberto pelo link, em 390 px: abrir não aceita nada.</sub></td>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-invitation-accepted-mobile.light.png" width="260" alt="Depois do aceite, em 390 px: página de Vértice Serviços Empresariais com a navegação da organização, em uma fileira que rola para o lado (Visão geral, Projetos e Membros à vista), o botão 'Novo projeto' e o cartão 'Primeiros passos', '0 de 2 feitos': criar um projeto, com a orientação de pedir para participar se ele já existe, e escrever as primeiras tarefas. Sobre o fim da página, o aviso 'Convite aceito', que diz que a pessoa agora participa de Vértice Serviços Empresariais como Gestor."><br><sub>Depois do aceite: a pessoa chega à organização que convidou, com o papel recebido.</sub></td>
  </tr>
</table>

Capturas reais do ambiente do Compose (imagem da aplicação e Keycloak), com as pessoas sintéticas
do realm local e as duas organizações fictícias do projeto. Os endereços de e-mail dos convites
são sintéticos (`example.test` não resolve para lugar nenhum). As telas que aparecem dentro da landing
são da própria interface, com dados de exemplo (seção 3.1). Todas as telas, por jornada:
[o Nexus em telas](../product/VISUAL_TOUR.md). Origem de cada captura:
[capturas](../assets/screenshots/README.md).

## 2. Arquitetura

**Uma página HTML por tela, sem roteador.** Cada tela é um documento real, listado em
`vite.config.js` (`PAGES`) e no catálogo do backend (`StaticPage`). Não existe fallback para
`index.html`: endereço desconhecido recebe a recusa do backend, e não a página de entrada com o
conteúdo errado. O estado que precisa sobreviver a uma navegação fica no servidor (sessão) ou na
URL.

```
frontend/
├── index.html, home.html,         páginas do produto (entradas do build)
│   organizations.html, new-organization.html,
│   overview.html, projects.html, project.html,
│   members.html, plan.html, checkout.html,
│   audit.html, settings.html, invitation.html
├── styleguide.html                referência do Design System (só desenvolvimento)
├── content-security-policy.js     políticas dos documentos, espelho das que o backend envia
├── src/
│   ├── features/                  uma pasta por tela ou capacidade
│   │   ├── entry/                 landing page: módulo, estilos e as imagens das telas que ela mostra
│   │   ├── home/                  início de quem entrou: para onde cada pessoa segue
│   │   ├── organizations/         lista e criação de organizações; configurações de uma delas
│   │   ├── dashboard/             página de uma organização: números, primeiro acesso, atividades
│   │   ├── members/               membros e convites de uma organização; aceite de convite
│   │   ├── projects/              lista de projetos com o uso do plano; página de um projeto, com
│   │   │                          as suas tarefas em quadro ou em lista
│   │   ├── plan/                  plano em vigor, consumo, comparação dos planos e pagamentos
│   │   ├── checkout/              contratação do PRO: meio de pagamento, cartão cifrado, QR Code e
│   │   │                          acompanhamento da cobrança
│   │   ├── audit/                 histórico de auditoria, com os filtros
│   │   └── styleguide/            referência do Design System
│   └── shared/
│       ├── api/                   cliente HTTP, CSRF, Problem Details, mensagens de erro, sessão,
│       │                          organizações, membros e nomes das pessoas de uma organização, uso
│       │                          do plano, assinatura, pagamentos, trilha de auditoria, escopo de
│       │                          organização, paginação por cursor, idempotência, caminho de um
│       │                          recurso
│       ├── components/            início comum das páginas internas, cabeçalho com seletor de
│       │                          organização, navegação e estados de uma organização, avatar,
│       │                          botão ocupado, confirmação, diálogo, campos, estado vazio,
│       │                          estado de erro, formulário, paginação, lista paginada, sessão
│       │                          encerrada, ícone, toast, diálogo de alteração, diálogo de edição
│       │                          com versão, o que as partes de uma página pedem a ela, Tab retido
│       │                          enquanto um modal abre, linha de detalhes de um item, item de uma
│       │                          pessoa, retorno do foco, região que lê os próprios dados, uso do
│       │                          plano, barra de proporção, números em destaque, campo com botão de
│       │                          copiar, página que o papel não abre
│       ├── styles/                tokens, tema do Bootstrap, base, layout, componentes, fontes
│       ├── brand/                 símbolo do Nexus (também é o favicon)
│       └── utils/                 construção segura de DOM, cancelamento, página restaurada,
│                                  endereços das páginas, identificadores, papéis, permissões por
│                                  papel, datas, nomes digitados, valores em reais, o que cada plano
│                                  oferece, situações de um pagamento, hora do servidor, mescla de
│                                  versões, nomes das situações de uma tarefa, textos dos eventos de
│                                  auditoria
└── tests/
    ├── unit/                      Vitest + jsdom
    └── e2e/                       Playwright: pages/ (backend simulado) e runtime/ (aplicação real)
```

Regras de dependência, as mesmas do backend em escala menor:

- `features/*` importa de `shared/*`; `shared/*` não importa de `features/*`; uma tela não importa
  de outra (o que duas precisam vai para `shared`).
- Dentro de `shared`, `api` não importa de `components`: a camada que fala com o backend não
  conhece a interface, e por isso pode ser testada e reutilizada sem DOM de tela.
- Nenhuma pasta é criada para uma capacidade que ainda não tem tela.
- Só `shared/api` chama `fetch`. O lint recusa `fetch` em qualquer outro arquivo de `src/`.

Quatro regras do projeto são impostas pelo ESLint, e não só pela revisão (`eslint.config.js`):

| Regra | Por quê |
|---|---|
| Nenhuma string vira DOM: `innerHTML`, `outerHTML`, `insertAdjacentHTML`, `document.write` e atributos `on*`/`style` por `setAttribute` são erro | Dado da API ou da URL é sempre escrito como texto (`el()` em `shared/utils/dom.js`); sem isso, um nome de projeto com marcação seria executado |
| `localStorage`, `sessionStorage` e `indexedDB` são erro | A sessão vive num cookie `HttpOnly`; nenhum token ou dado de negócio fica ao alcance de um script |
| `fetch` só em `shared/api` | Toda requisição passa pelo cliente único: mesma origem, token CSRF nas mutações, erro sempre como `ApiError` |
| Direção dos imports: uma tela só importa da própria pasta, de `shared` e de pacotes; `shared` não importa de `features`; `shared/api` não importa de `components` | A regra de dependência acima deixa de depender da atenção de quem revisa: uma tela que importa de outra, ou o cliente HTTP que passa a conhecer um componente, reprova o lint |

`tests/unit/lint-rules.test.js` prova que as quatro regras reprovam o código que deveriam reprovar:
uma regra desligada por engano falha o teste.

## 3. Direção visual e Design System

Identidade própria, de produto empresarial: áreas de trabalho claras e limpas dentro de uma moldura
azul profunda. A ideia é a do nome: um nexo é o que liga as partes. Ela aparece na marca (um N com um
ponto aceso), na malha de pontos ligados das faixas escuras e na barra do andamento. Cada cor forte
tem um papel, e as telas não usam todas ao mesmo tempo:

| Cor | Para que serve |
|---|---|
| Azul profundo | A moldura da aplicação (cabeçalho e navegação) e as faixas escuras da landing |
| Azul elétrico | A ação principal, os links, a seleção e o foco |
| Violeta | Só o plano PRO |
| Ciano | O ponto aceso da marca e o foco, os ícones e os rótulos sobre o azul profundo |
| Verde, âmbar e vermelho | Sucesso, atenção e erro ou ação destrutiva; nunca decoração |

| Elemento | Decisão | Onde |
|---|---|---|
| Tokens | Dois níveis: primitivos (escalas de cor, espaço, tipo) e semânticos (texto, superfície, borda, ação, plano PRO, perigo). Componentes usam só os semânticos | `shared/styles/tokens.css` |
| Cor | Azul de 50 a 950 (ação principal em 600, moldura em 950), violeta, ciano, neutros frios de 0 a 900 e as cores de situação | idem |
| Gradientes | Três, com uso medido: a ação principal, as faixas escuras e o plano PRO. Toda parada é opaca, para o contraste do texto em cima ser mensurável | idem |
| Tipografia | Inter variável no texto e Sora variável em títulos, marca e números grandes. As duas são servidas pela própria aplicação (licença SIL OFL 1.1, pacotes `@fontsource-variable/inter` e `@fontsource-variable/sora`); nenhuma fonte vem de terceiros | `shared/styles/fonts.css` |
| Escalas | Tipo de 12 a 60 px (texto padrão em 15 px), espaço em múltiplos de 4 px | `tokens.css` |
| Ícones | Lucide (licença ISC), importados um a um como dados e desenhados em SVG pelo componente `icon`; nenhum emoji como ícone | `shared/components/icon.js` |
| Movimento | Animações curtas, que respondem a algo que aconteceu (seção 3.12) | `shared/styles/motion.css` |
| Marca | Símbolo próprio (um N com um ponto aceso, sobre um quadro azul), logotipo em texto e a malha de pontos ligados das faixas escuras | `shared/brand/` |
| Bootstrap | 5.3, usado como base de grade e de comportamento (modal, dropdown, offcanvas, tooltip, toast), com as variáveis redefinidas pelos tokens. O CSS do Bootstrap entra numa camada de cascata abaixo da do projeto | `shared/styles/bootstrap-theme.css`, `main.css` |
| Tema | Claro. Não há tema escuro nesta entrega | — |

Componentes disponíveis, todos visíveis em `styleguide.html` com os estados normal, foco,
desabilitado, ocupado, sucesso e erro quando se aplicam: botões, campos de formulário, seleção,
caixas de marcação, badges, avatares, alertas, tabela, trilha de navegação, paginação, esqueleto de
carregamento, estado vazio, diálogo, painel lateral, menu, dica de contexto, toast e confirmação
de ação destrutiva.

Quatro componentes trabalham com a API e por isso têm comportamento, não só aparência (`WEB-02`).
Na referência eles rodam sobre dados em memória e erros no formato do cliente HTTP: é o mesmo
código que uma tela executa, sem servidor.

| Componente | O que garante | Onde |
|---|---|---|
| Formulário com envio | Um envio por vez (segundo Enter ou clique é ignorado), botão ocupado e liberado em qualquer desfecho, com o foco de volta nele se era onde estava (o navegador tira o foco de um controle que fica desabilitado), erro de campo ligado ao campo (`aria-invalid`, `aria-describedby`) com foco no primeiro, erro do formulário anunciado e focado, conteúdo digitado nunca apagado por uma falha | `shared/components/form.js` |
| Estado de erro | Um texto por tipo de falha, "Tentar novamente" só quando a falha pode passar sem a pessoa mudar o pedido (inclusive a sessão encerrada, que volta quando ela entra de novo), código de suporte só quando o suporte teria o que procurar, sem anúncio próprio quando a página já anunciou a sessão encerrada | `shared/components/error-state.js` |
| Paginação | "Anterior" e "Próxima" (a API não tem total nem número de página), as duas direções bloqueadas enquanto uma página carrega, página anunciada a leitores de tela, foco mantido no controle, ou devolvido à lista quando o controle some | `shared/components/pagination.js` |
| Sessão encerrada | Aviso único (diálogo próprio, ou alerta dentro do diálogo ou painel aberto ou ainda abrindo, fora da área que a tela redesenha), entrada em outra aba, retomada sem perder a página nem o foco, identidade conferida a cada retorno à aba (seção 5.3) | `shared/components/session-recovery.js` |

<table>
  <tr>
    <td width="50%"><img src="../assets/screenshots/web-design-system-tokens.light.png" alt="Referência do Design System: a marca nas versões clara e escura; as escalas de azul, violeta, ciano e neutra, as cores de sucesso, atenção e erro e os três gradientes; e a escala tipográfica, com Sora nos títulos e Inter no texto."></td>
    <td width="50%"><img src="../assets/screenshots/web-design-system-components.light.png" alt="Referência do Design System: botões em todas as variações e estados, campos de formulário com validação de erro e de sucesso, um formulário com envio simulado, badges de situação de tarefa, avatares, os quatro tipos de alerta, uma tabela de tarefas com trilha de navegação e uma lista paginada."></td>
  </tr>
</table>

O contraste faz parte do contrato: `tests/unit/design-tokens.test.js` lê `tokens.css` e falha
quando um par de texto fica abaixo de 4,5:1, uma borda de controle abaixo de 3:1 (WCAG 2.1 AA) ou duas
cores da barra de andamento se confundem em alguma forma de daltonismo.
Os dados que aparecem na referência são fictícios e existem só para mostrar os componentes.

Acessibilidade verificada por teste em cada página: sem violação do axe-core nas regras WCAG 2.1
A e AA, indicador de foco em cada parada do teclado, navegação por teclado dos menus e diálogos,
retorno do foco ao fechar e respeito a `prefers-reduced-motion`. Uma revisão manual completa é a
entrega `WEB-11`.

O indicador de foco é conferido contra o repouso (`tests/e2e/support/focus.js`): o controle em
foco precisa mostrar um contorno ou um anel que ele não tem em repouso. Ler só o estilo em foco
não prova nada, porque um botão com sombra de repouso tem `box-shadow` o tempo todo. Foi assim que
os botões primário e secundário ficaram sem anel de foco desde a fundação (`WEB-01`), com o teste
verde, até a revisão da landing page. A causa está na cascata: o CSS do Bootstrap fica numa camada
abaixo da do projeto, e uma declaração fora de camada vence qualquer declaração em camada, seja
qual for a especificidade. A sombra de repouso do botão, escrita fora de camada, vencia o
`:focus-visible` do Bootstrap. O anel agora é declarado pelo próprio tema
(`shared/styles/bootstrap-theme.css`).

O axe não decide o contraste de todo texto: o que fica sobre gradiente, imagem ou
pseudo-elemento, e o texto da mesma cor do fundo, ele devolve como "a revisar", e não como
violação. Um título na cor da própria faixa passava assim. Por isso o verificador comum
(`tests/e2e/support/accessibility.js`) mede esses casos no navegador, contra o fundo opaco mais
próximo ou ao longo do gradiente, percorrido de parada em parada em passos pequenos: o ponto mais
escuro de um gradiente pode ficar entre duas paradas. Ele reprova o que fica abaixo do mínimo e
também o que não consegue medir: cor ou camada translúcida, opacidade reduzida, imagem de fundo
que possa ficar atrás do texto, gradiente fora de sRGB e elemento dentro de frame ou de shadow
tree. É uma medição por amostragem sobre os estilos computados, não uma renderização: não enxerga
um elemento desenhado entre o texto e a superfície, e considera que a marca pequena de um controle
(a seta de uma seleção, o ícone de validação) fica ao lado do texto, e não atrás dele.

O verificador lê a página em repouso. Um componente que aparece passa por um instante em que não
está oculto nem pronto: o Bootstrap desenha o aviso sem opacidade, espera a duração de uma
transição e só então o faz surgir (medido no aviso desta interface: cerca de 150 ms sem opacidade
e 150 ms de fade), e o Playwright já o considera visível desde o primeiro desses instantes. Uma
análise feita logo depois de `toBeVisible` lia, de vez em quando, o aviso pela metade e acusava
como contraste insuficiente um estado que ninguém lê. Foi assim que a verificação da página da
organização falhou uma vez no pipeline da `main`, com a mesma árvore que tinha acabado de passar
no pull request. O verificador espera por dois sinais, porque nenhum cobre as duas etapas: as
classes que o Bootstrap mantém em um componente entre os dois estados (`showing`, `hiding`,
`collapsing`), que são o único indício da espera que antecede o fade, e toda transição ou animação
em curso que tenha fim (a que se repete para sempre, como o indicador de carregamento, é o repouso
do elemento). Se a página não para em cinco segundos, o teste falha dizendo o que ainda se move.
`accessibility-check.spec.js` prova as duas etapas sem depender da velocidade da máquina: o fade é
alongado pelo relógio de animações do navegador, e a etapa anterior é mantida pela classe. O teste
continua responsável por esperar o que ainda vai ser criado: o verificador não tem como saber que
um aviso está para aparecer.

### 3.1 Landing page (`WEB-03`)

A página `/` é um documento estático: tudo o que o visitante lê está no HTML, então ela está
completa antes de qualquer script e para quem navega sem JavaScript. A navegação entre seções usa
âncoras e as perguntas usam `<details>` nativo. O único script (`entry-page.js`) adapta os botões
de entrada quando o navegador já tem sessão, mostra o aviso de sessão encerrada e dá movimento aos
blocos que entram na tela.

| Bloco | Âncora | O que traz |
|---|---|---|
| Aviso do ambiente | — | "Ambiente de demonstração": nenhum dinheiro real é cobrado nesta versão, a contratação do PRO usa um provedor de pagamento de testes, e os dados informados devem ser fictícios |
| Apresentação | — | Título, resumo, "Entrar", "Conhecer os recursos", o limite do FREE e duas telas do produto: o dashboard no computador e a lista de projetos no telefone |
| Recursos | `#features` | Projetos com participantes, uso do plano e arquivamento; tarefas com responsável, prazo e situação. Cada um ao lado da sua tela |
| Colaboração | `#collaboration` | Três passos (criação da organização, convite por link, aceite pela pessoa convidada), a tela de membros e o que cada um dos cinco papéis pode fazer |
| Segurança | `#security` | Separação por organização no banco, permissões conferidas no servidor, auditoria que a aplicação não edita, senha que não passa pela aplicação |
| Planos | `#plans` | FREE e PRO lado a lado: limite, preço e período. O PRO traz o aviso "Contratação em ambiente de testes" e nenhum botão de compra, porque o plano é contratado dentro de uma organização. Abaixo, o que acontece no fim do período e a nota de que o valor é o da homologação e nenhum dinheiro real é cobrado |
| Perguntas | `#faq` | Sete perguntas e respostas. A primeira diz o que já funciona nesta versão |
| Chamada final e rodapé | — | "Entrar", com o que a entrada dá hoje, e os mesmos links das seções |

O cabeçalho fica fixo no topo, para a entrada estar sempre a um clique. Os links das seções
aparecem nele a partir de 992 px; abaixo disso não caberiam ao lado da marca e do botão, e o
rodapé os repete em qualquer largura. Não há menu que dependa de script.

Regras da página, que valem para qualquer texto público do produto:

- **Só afirma o que o backend já impõe.** Cada número e cada regra tem uma fonte no repositório
  (tabela abaixo). O que não existe é dito como tal: o cadastro aberto e desfazer um arquivamento.
- **Diz em que ambiente a pessoa está.** Tudo o que a página descreve tem tela, mas o pagamento passa
  por um provedor de testes. Por isso o aviso "Ambiente de demonstração" é a primeira coisa do
  conteúdo, os passos da colaboração são descritos, e não escritos como ações que a página oferece, e a
  chamada final promete só o que existe. O aviso sai quando houver autorização para cobrar de verdade; a
  revisão `WEB-11` confere o texto inteiro.
- **Não promete mais do que a aplicação garante.** A senha fica no provedor de identidade, que faz
  parte do produto: a página diz que a aplicação não a recebe, e não que ela não é guardada. A
  auditoria é imutável para a aplicação; quem administra o banco está fora dessa garantia
  ([auditoria](AUDIT.md)), e a página não afirma o contrário. O preço do PRO é o aprovado para
  desenvolvimento e homologação (`GOV-38`), e a página diz isso ao lado dele.
- **Nada inventado.** Nenhum cliente, depoimento, número de usuários, certificação ou resultado
  comercial.
- **As telas são do produto.** As figuras são capturas da própria interface, refeitas por
  `npm run images:landing` (`tests/captures/landing-images.js`): o script abre as páginas de verdade,
  com as respostas do backend simuladas e uma organização de exemplo, e grava só os arquivos que a
  página usa. A legenda diz que os dados são de exemplo, e a descrição diz o que cada tela mostra. Quem
  muda uma dessas telas roda o comando na mesma entrega; nada refaz as imagens sozinho. Os arquivos são
  WebP, em duas larguras, e o telefone recebe uma captura feita em telefone, e não a do computador
  reduzida até ficar ilegível. `landing-images.test.js` confere que cada arquivo citado existe, que
  nenhum sobra e que as medidas escritas na página são as do arquivo.
- **Um número, um só valor.** O limite do FREE e a validade do convite aparecem em mais de um
  lugar (texto e descrição das figuras). Um teste confere que todos dizem o mesmo e que
  nenhum outro prazo ou limite escrito em algarismos aparece na página.
- **Papéis em português.** Proprietário (`OWNER`), Administrador (`ADMIN`), Gestor (`MANAGER`),
  Membro (`MEMBER`) e Leitor (`VIEWER`). É o vocabulário das próximas telas.

| Afirmação da página | Fonte |
|---|---|
| FREE com 5 projetos ativos, PRO com 50 | Catálogo de planos (`plan-catalog-and-entitlements.sql`), [planos e limites](ENTITLEMENTS.md) |
| PRO por R$ 49,90, 30 dias, pagamento único, sem renovação automática | Decisão `GOV-38` do [checklist](../PROJECT_CHECKLIST.md), aprovada para desenvolvimento e homologação, sem cobrança real. A página é estática e escreve o preço; um teste o confere contra `shared/utils/plans.js`, e outro confere esse arquivo contra o catálogo gravado (seção 3.7) |
| Fim do PRO devolve a organização ao FREE, com os dados preservados; acima do limite, novos projetos só voltam a ser criados quando o número de ativos fica abaixo dele | [Planos e limites](ENTITLEMENTS.md), [ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md), `GOV-38` |
| Arquivar libera a vaga e não pode ser desfeito | [Arquivamento de projetos](PROJECT_ARCHIVING.md) |
| Convite por link, mostrado uma vez, válido por 7 dias, sem envio de e-mail, aceito só pelo e-mail convidado e verificado | [Convites](INVITATIONS.md), `Invitation.VALIDITY`. O backend devolve o token uma única vez, na resposta da criação; a tela de membros o apresenta como link, uma única vez (seção 3.3) |
| O que cada papel pode fazer e quem vê quais projetos | [Matriz de permissões](../product/ACCESS_CONTROL_MATRIX.md) |
| Separação aplicada pelo banco em cada consulta | [RLS por organização](TENANT_ROW_LEVEL_SECURITY.md) |
| Auditoria que a aplicação não edita nem apaga, lida por proprietários e administradores | [Auditoria](AUDIT.md): a role da aplicação só insere, e gatilhos recusam alteração, exclusão e esvaziamento |
| A aplicação não recebe a senha; sessão em cookie que o script não lê | [Sessão do navegador](../security/BROWSER_SESSION.md), [ADR-004](../adr/ADR-004-oidc-bff-and-resource-server.md) |
| Sem cadastro aberto | Realm local (`infra/keycloak/realm/nexus-realm.json`, `registrationAllowed: false`) |

### 3.2 Autenticação, onboarding e organizações (`WEB-04`)

As primeiras telas do produto. O login é o do provedor de identidade (Keycloak, seção 3.13),
iniciado no backend: a interface não tem formulário de senha nem autenticação própria. O que esta
entrega acrescenta é o caminho de quem entrou: a primeira organização, a lista, a troca entre
organizações e o aceite de um convite.

**Toda página interna começa do mesmo jeito** (`openAppPage`, em
`shared/components/app-page.js`), para que nenhuma esqueça um passo:

1. Lê a sessão. Sem sessão, vai para a entrada, que explica quando a sessão terminou pelos
   limites de tempo. Nada mais é pedido para um visitante.
2. Passa a observar a sessão (`watchSession`, seção 5.3): um `401` posterior vira um aviso único,
   e a página não é reaproveitada por quem entrar depois no mesmo navegador.
3. Lê as organizações da pessoa, de que o cabeçalho precisa em toda página.
4. Desenha o cabeçalho e entrega à página o que foi lido.

Falha em qualquer passo mostra o estado de erro compartilhado, com nova tentativa. Se só a lista
de organizações falha, o cabeçalho ainda é desenhado com o menu da conta: a pessoa precisa
conseguir sair.

| Página | Estados | O que pede à API (`/app/api/v1`) |
|---|---|---|
| `/home` | Carregando; sem sessão (vai à entrada); com sessão (segue para a primeira tela); erro | `GET /session`, `GET /organizations` |
| `/organizations` | Carregando; vazio (por quê, e os dois caminhos: criar uma ou abrir o link do convite recebido); lista; erro | As mesmas |
| `/new-organization` | Carregando; formulário; recusa no campo ou no formulário, sem apagar o que foi digitado; criada (vai para a organização); erro | As mesmas e `POST /organizations` |
| `/overview?organization=<id>` | Carregando; conteúdo, com carregamento e erro próprios em cada parte; suspensa; não encontrada; erro | As mesmas e, da organização, `GET /summary`, `GET /usage` e, só para proprietário e administrador, `GET /audit` (seção 3.6) |
| `/invitation#token=<token>` | Carregando; link sem token; sem sessão; com sessão; recusado; aceito (vai para a organização); erro | As mesmas e `POST /invitations/accept` |

**Para onde vai quem entra.** O backend manda todo login bem-sucedido para `/home`, endereço fixo
(seção 4). A página lê a sessão e as organizações e segue para um de três caminhos da própria
origem (`features/home/start-destination.js`):

| Organizações da pessoa | Destino | Por quê |
|---|---|---|
| Nenhuma | `/new-organization` | Ainda não há nada para mostrar; é o primeiro acesso da jornada J1 |
| Exatamente uma, ativa | `/overview?organization=<id>` | Uma lista de uma linha seria uma parada sem escolha |
| Duas ou mais, ou uma só e suspensa | `/organizations` | A pessoa escolhe; a lista diz qual está suspensa e o que isso significa, em vez de abrir uma página que só recusa |

A troca usa `location.replace`: `/home` não fica no histórico, então o botão de voltar não cai
numa página que sai de novo na mesma hora.

**A organização fica no endereço.** `?organization=<id>` é a única fonte de "qual organização
está na tela" (`shared/utils/app-routes.js`). Uma variável não sobrevive à navegação entre
documentos, e web storage é compartilhado por todas as abas: com ele, duas abas em duas
organizações se sobrescreveriam. No endereço, cada aba carrega a sua, a recarga a mantém e nada
que uma aba faz muda o que a outra mostra. O endereço é entrada como outra qualquer: o valor
precisa aparecer uma única vez e ter a forma de um UUID v4, é passado a minúsculas e então preso a
um escopo (`createOrganizationScope`, seção 5.2), pelo qual passam todas as requisições da página.
Quem digita o identificador de uma organização alheia recebe do backend o mesmo `404` de uma que
não existe, e a tela mostra o mesmo estado nos dois casos.

**Cabeçalho** (`shared/components/app-header.js`), igual em toda página interna:

- A marca leva a `/home`.
- O seletor nomeia a organização em tela ("Organizações" nas páginas que não são de uma só).
  Cada entrada é um link comum para a página daquela organização, com o papel da pessoa e, quando
  é o caso, a palavra "Suspensa"; a atual é marcada com `aria-current` além do sinal visual.
  Escolher uma é navegar: nada é gravado, e a aba aberta em outra organização não é afetada. O
  menu termina com "Ver todas as organizações" e "Nova organização".
- O menu da conta mostra o nome gravado no login (`displayName` do contrato de sessão, publicado
  desde esta entrega), o identificador da identidade na plataforma e "Sair". Sem nome no provedor
  de identidade, o menu se chama "Menu da conta" e o avatar mostra um ícone de pessoa.
- As iniciais do avatar são desenhadas pelo CSS a partir de um atributo, e não escritas como
  texto: texto dentro de um controle faz parte do rótulo visível dele, e "BL Bruno Lima" não está
  contido no nome acessível do menu (WCAG 2.5.3).
- Sair chama a API uma vez, por mais que o botão seja acionado, e só segue para o endereço de
  saída do provedor se ele for `http` ou `https`.

**Criação da organização.** Nome e identificador (o identificador é sugerido a partir do nome, sem
acentos e com hífens, até a pessoa editá-lo). As regras de forma repetem as do backend (nome com
até 150 caracteres; identificador de 3 a 63, minúsculas, números e hífens entre eles) só para dar
resposta imediata: o backend valida de novo, e é ele que diz se o identificador já está em uso. O
tamanho do nome é contado como o backend conta (caracteres compostos, e uma sequência de espaços
como um só), para que a tela não recuse um nome que ele aceitaria. O backend também recusa
caracteres de controle e de direção de texto, que chegam sem ser vistos num nome colado; o código
da recusa é o mesmo do tamanho, então o texto cobre as duas causas e diz o que fazer com a segunda.
A ajuda do identificador diz só o que o backend faz: ele é único na plataforma e não muda depois (a
alteração de configurações troca apenas o nome). O que o backend faz numa transação, e a tela
apenas relata: cria a organização, torna a pessoa proprietária, inicia o plano FREE com o uso
zerado e registra a criação na auditoria ([provisionamento](ORGANIZATION_PROVISIONING.md)). O
pedido é enviado uma vez: o formulário aceita um envio por vez e leva uma chave de idempotência que
continua a mesma enquanto o conteúdo é o mesmo. Quando a resposta se perde, a página procura na lista
da pessoa uma organização com aquele identificador, que é único na plataforma: se ela apareceu, segue
como um sucesso. Senão, orienta a enviar de novo sem alterar os dados e sem sair da página: a segunda
tentativa recebe a resposta da primeira, em vez de criar outra organização. Dados diferentes seriam
outro pedido, com outra chave: antes de enviá-los a página confere o que houve com o primeiro, e
não envia nada se ele já criou a organização ou se não foi possível conferir. Para quem ainda não
participa de nenhuma organização o título é "Crie sua organização" e não existe "Cancelar", porque
não há para onde voltar; no primeiro login na plataforma (`firstAccess`), o texto também dá as
boas-vindas. Criada, a pessoa vai para a página da organização, que confirma com um aviso e tira a
marca do endereço, para que uma recarga não o repita. A marca é só uma dica escrita num endereço,
que qualquer pessoa pode digitar: o aviso afirma apenas o que a resposta do backend sustenta. Quem
cria uma organização é proprietário dela, então a marca de criação na página de quem não é
proprietário não confirma nada, e é retirada do mesmo jeito.

**Página da organização.** Confirma onde a pessoa está e o que pode fazer ali: nome, identificador
e situação da organização, e o papel da pessoa com o que ele permite
([matriz de permissões](../product/ACCESS_CONTROL_MATRIX.md)). A situação é lida da resposta, e
não presumida: uma situação que a página não conhece aparece como "Não informada", nunca como
"Ativa". Desde o `WEB-05` esta página é o dashboard da organização (seção 3.6).

**Organização suspensa.** Continua na lista e no seletor, com a palavra "Suspensa". A página dela
não mostra dado algum: o backend responde `403 tenant.suspended` a toda operação, e a tela nomeia
a organização (pelo que a lista devolveu), explica que os dados estão preservados e que nada pode
ser consultado nem alterado até a reativação, e diz quem resolve: só a equipe que opera a
plataforma suspende e reativa ([runbook](../operations/runbooks/organization-suspension.md)). Uma
pessoa com uma única organização, suspensa, cai na lista, e não nessa página.

**Aceite de convite.** O link é `/invitation#token=<token>`. O token fica no fragmento, a parte
do endereço que o navegador não envia a servidor nenhum: não chega a log de acesso, proxy, trace
nem `Referer`, e só é transmitido no corpo do pedido que aceita. Não é gravado em web storage nem
em cookie; vive no endereço da aba, e por isso uma recarga o mantém.

- O fragmento do endereço fica reservado ao token enquanto a página está aberta. O link "Ir para
  o conteúdo" é `href="#main"`: seguido como link, trocaria o token por `#main`, e uma recarga não
  encontraria convite algum. Nesta página ele só move o foco para o conteúdo e deixa o endereço
  como está. E se o fragmento mudar com a página aberta (outro link de convite colado na mesma
  aba, ou o histórico), a página se recarrega e lê o que o endereço diz agora, em vez de mostrar
  um endereço e aceitar o convite de outro.
- Abrir o link não aceita nada. O pedido sai quando a pessoa aciona "Aceitar convite", uma vez, e
  a página nunca o repete. Aceito o convite, o botão continua ocupado até o navegador sair da
  página: um segundo acionamento nesse intervalo enviaria o token já usado e desenharia "não está
  mais disponível" sobre um convite que acabou de ser aceito.
- Sem sessão, a página explica o convite e oferece a entrada **em outra aba**
  (`target="_blank" rel="noopener"`). O login sempre volta ao endereço fixo `/home`, e o token só
  existe no endereço desta aba: sair dela para entrar perderia o convite, e levá-lo através do
  login exigiria guardá-lo. O cookie de sessão é compartilhado pelas abas, então entrar lá é
  entrar aqui: a página relê a sessão quando volta a ficar visível e pelo botão "Já entrei". O
  botão distingue "ainda não há sessão" de "não foi possível verificar" (falha de conexão), e,
  quando encontra a sessão, leva o foco para o título do estado seguinte.
- Com sessão, a página diz com que conta a pessoa entrou e o que aceitar significa. Se outra conta
  entrar em outra aba, a página se recarrega para quem está logado agora, mantendo o convite (as
  demais páginas vão para o início; aqui o convite é o motivo de a pessoa ter vindo).
- A recusa é dita pelo código, nunca pelo texto do servidor:

  | Código | O que a pessoa lê | Botão de aceitar |
  |---|---|---|
  | `invitation.not_found` | Não há convite para a conta: link incompleto ou convite de outro e-mail (o backend não distingue, e o texto também não) | Sai |
  | `invitation.not_pending` | Já aceito, cancelado ou vencido | Sai |
  | `invitation.already_member` | A pessoa já participa: a organização está na lista dela | Sai |
  | `invitation.inviter_not_authorized` | Quem convidou não pode mais conceder o papel | Sai |
  | `organization.membership_already_exists` | A participação foi registrada por outro pedido ao mesmo tempo | Sai |
  | `invitation.recipient_unverified` | O e-mail da conta ainda não foi confirmado no provedor | Fica |
  | `tenant.suspended`, `429`, `503` | Texto compartilhado (seção 5.1) | Fica |
  | Sem resposta, `500` | A página lê de novo as organizações da pessoa. Se há exatamente uma nova, diz "Você já participa de …" e oferece abri-la, sem ir para lá sozinha: ela pode ter entrado por outro convite, aceito em outra aba. Senão, "Não foi possível confirmar o resultado da operação", com o link "Ver suas organizações" | Fica: um convite só pode ser usado uma vez |

  Quando o botão sai, entra "Ver suas organizações", que recebe o foco se o botão o tinha. Uma
  sessão que termina no momento do aceite é anunciada uma vez, pelo aviso de sessão (seção 5.3),
  e a escolha "Ir para a página de entrada" é seguida.
- Aceito, o navegador vai para a página da organização com `location.replace`: o endereço que
  guarda um token já usado sai do histórico da aba.

A regra do convite (quem pode aceitar, validade, papel) é toda do backend
([convites](INVITATIONS.md)); a forma do token conferida na tela (43 caracteres) só evita um
pedido para um link cortado.

### 3.3 Membros e convites (`WEB-06`)

A página `/members?organization=<id>` reúne duas listas e as alterações que cada uma aceita: quem
participa da organização e com que papel, e quem foi convidado. As regras são todas do backend
([administração de membros](MEMBER_ADMINISTRATION.md), [convites](INVITATIONS.md),
[matriz de permissões](../product/ACCESS_CONTROL_MATRIX.md)); a tela mostra o que o papel da
pessoa permite, diz as consequências antes de cada alteração e trata cada recusa pelo código.

**O que cada papel encontra.** O papel vem da lista de organizações lida quando a página abriu
(`shared/utils/permissions.js`). Isso é cortesia, e nunca controle: o backend julga cada pedido
com o papel em vigor naquele instante, e a tela trata a recusa.

| Papel | Membros | Convites |
|---|---|---|
| Proprietário | Lê, altera qualquer papel e remove qualquer pessoa, inclusive a si | Lê, cria para qualquer papel e revoga qualquer pendente |
| Administrador | Lê; altera e remove quem não é proprietário; não concede o papel de proprietário | Lê, cria para qualquer papel menos proprietário e revoga os pendentes que não são para proprietário |
| Gestor | Lê | Não vê a lista: uma nota diz quem convida. Nenhum pedido de convites sai do navegador |
| Membro e Leitor | Não leem: a página diz "Seu papel não dá acesso aos membros", com o papel da pessoa e o caminho de volta. Nenhum pedido de membros sai do navegador | Idem |

O cabeçalho da página e o da visão geral ganharam a navegação da organização
(`shared/components/organization-nav.js`): "Visão geral", "Projetos" (desde a seção 3.4), "Membros",
"Plano" (desde a seção 3.7), "Auditoria" e "Configurações" (desde as seções 3.8 e 3.9), com a atual
marcada por `aria-current`. "Membros" só é oferecida a quem lê a lista de membros, e as duas últimas, a
proprietário e administrador; membro e leitor veem "Visão geral", "Projetos" e "Plano", e na página de
membros, que eles não leem, nenhuma aparece marcada. Para uma organização suspensa e para um endereço
que não é de uma organização da pessoa, a navegação não é desenhada.

| Estado da página | Quando | O que mostra |
|---|---|---|
| Carregando | Até a sessão e as organizações chegarem | O esqueleto que já está no documento |
| Conteúdo | Papel que lê membros | As duas listas (ou a lista e a nota, para gestor), cada uma com carregamento, vazio, erro com nova tentativa e paginação próprios (`shared/components/paged-list.js`) |
| Sem permissão | Membro ou leitor | A explicação, sem pedir nada à API |
| Suspensa | A organização está suspensa: ao abrir, ou descoberto depois por uma alteração ou pela leitura de uma das listas (`403 tenant.suspended`) | O mesmo estado da visão geral (`shared/components/organization-states.js`): nome, explicação e nenhum dado |
| Não encontrada | Endereço sem organização da pessoa, ou `404 tenant.not_found` no meio do uso, numa alteração ou numa leitura (a pessoa foi removida) | O mesmo estado da visão geral |

Quando a página passa a "suspensa" ou "não encontrada" por causa de uma resposta, o que estava em
curso é cancelado, um diálogo aberto é fechado sem repetir a notícia, a navegação da organização
sai, o título do documento deixa de citar a organização e o foco do teclado vai para o conteúdo
da página, e não para o documento. Qualquer pedido descobre isso, e não só uma alteração: trocar
para "Removidos", ir para a página seguinte ou a releitura depois de uma mudança chegam à página
pelo mesmo caminho (`onFailure` da lista), e o estado é desenhado uma vez mesmo quando as duas
listas recebem a recusa. Daí em diante a página não pede mais nada àquela organização: uma
alteração que ainda estava em curso diz o que fez, mas não manda reler listas que não existem
mais. Só o código decide a troca de estado: sob uma organização, `404` também é a resposta para
um membro ou um convite que não existe mais (`organization.member_not_found`,
`invitation.not_found`), e esses casos atualizam a lista em vez de trocar a página. O seletor de
organizações do cabeçalho continua mostrando a organização até a próxima carga da página (seção
9).

**Lista de membros.** Nome, a marca "Você" na própria pessoa, a data de entrada e o papel, 25 por
página, com "Anterior" e "Próxima" sobre a paginação por cursor do cliente (seção 5.2). O único
filtro é o que a API oferece: a situação, "Ativos" ou "Removidos", num controle de duas opções
(botões de rádio reais, operados pelas setas) aplicado assim que é escolhido. Não há busca por
nome: o contrato não tem esse parâmetro, e filtrar só a página carregada esconderia pessoas sem
avisar. Quem não tem nome gravado aparece como "Pessoa sem nome (final 9da4)", com os quatro
últimos caracteres do identificador para distinguir duas pessoas assim. **Quem foi removido aparece
sem nome**, como "Pessoa removida (final …)", com o papel que tinha e as datas de entrada e de
saída ("Saiu em"): o backend só responde o nome de quem participa da organização naquele momento
(`GOV-27`), e a vista "Removidos" explica isso numa linha acima da lista, para que a ausência não
pareça defeito.

**Alterar papel.** Um diálogo com os papéis que a pessoa pode conceder, cada um com o que permite
(as mesmas frases da landing), e o atual já marcado. Ao escolher outro, o diálogo mostra, e
anuncia a quem usa leitor de tela, o que mais muda junto (`features/members/role-change.js`):

| Mudança | O que o diálogo avisa |
|---|---|
| De proprietário ou administrador para gestor, membro ou leitor | Os convites pendentes que a pessoa emitiu são revogados (`GOV-33`) |
| De proprietário para administrador | Só os convites pendentes para o papel de proprietário são revogados |
| Para leitor | As tarefas abertas atribuídas à pessoa em projetos ativos ficam sem responsável, e voltar a outro papel depois não as devolve |
| O próprio papel | A mudança vale na hora, e só quem tiver autoridade poderá desfazê-la |

Salvar o papel que a pessoa já tem não envia nada: o diálogo pede outro papel ou o cancelamento.
Depois de salvar, um aviso confirma e, quando o diálogo fecha, as duas listas são lidas de novo
(rebaixar alguém revoga convites). Quem altera o próprio papel deixa de ter a página que está
vendo: se o papel novo ainda lê membros, a página é recarregada com ele; se não, o navegador vai
para a visão geral.

**Remover.** Sempre confirmado antes, com as consequências na pergunta: a pessoa perde o acesso
na hora, sai dos projetos de que participa, **todas** as tarefas atribuídas a ela ficam sem
responsável, inclusive as concluídas, e os convites pendentes que emitiu são revogados; o
histórico é preservado, e para voltar ela precisa de outro convite. A remoção é mais ampla que o
papel de leitor, que só desatribui as tarefas abertas de projetos ativos
([tarefas](TASKS.md), seção 4), e a pergunta diz isso com as palavras do que acontece. Na própria linha o botão se chama "Sair da organização", e depois da saída o
navegador vai para a lista de organizações, porque nada daquela organização pode continuar na
tela. A única pessoa proprietária ativa não é rebaixada nem removida: o backend responde
`409 organization.last_owner`, e a tela diz para dar o papel de proprietário a outra pessoa antes.
A tela não esconde esses botões por conta própria: quantos proprietários existem é um fato de
todas as páginas da lista, que só o backend conhece inteiro.

**Convidar.** O formulário pede o e-mail e o papel (só os que a pessoa pode conceder) e avisa,
antes do envio, que o Nexus não manda e-mail. Criado o convite, **o mesmo diálogo passa a mostrar
o link, uma única vez**:

- O link é `/invitation#token=<token>`, montado no navegador com o token que a API devolve só na
  resposta da criação. Resposta sem um token na forma esperada é tratada como alteração sem
  confirmação, e nunca como convite criado sem link.
- O diálogo deixa de fechar por Escape, por clique fora, pelo botão de fechar e por "Cancelar"
  **a partir do envio da criação**, e não só depois da resposta: fechado durante o pedido, ele
  levaria consigo o único lugar em que o link aparece, e existiria um convite cujo link ninguém
  viu. Com o link na tela, só o botão "Já copiei o link" o fecha. O texto diz que o link aparece
  somente agora.
- "Copiar link" usa a área de transferência do navegador e confirma no próprio botão e numa
  mensagem. Sem área de transferência (permissão negada, navegador antigo), o link fica
  selecionado no campo e a tela diz como copiar com o teclado ou pelo menu do aparelho; o botão
  não afirma uma cópia que não aconteceu.
- O link não é guardado em lugar nenhum: não vai para web storage, cookie, endereço nem aviso
  (toast), e sai do documento com o diálogo (um teste confere cada um desses lugares). Escrever no
  console é proibido pelo lint em todo o código da interface. Um link perdido se resolve revogando
  o convite e criando outro, e a tela diz isso.
- Junto do link: até quando ele vale (o dia **e a hora** que a API devolveu, no fuso do
  navegador: o convite vence num instante, e não no fim de um dia), com que e-mail a pessoa
  precisa entrar, e que a entrega é de quem convidou.

As recusas do formulário vão para o campo quando são dele: `invitation.already_pending` ("Já
existe um convite pendente para este e-mail. Revogue-o na lista antes de criar outro.") e
`invitation.invalid_email`. O endereço é conferido na tela só para pegar um deslize antes do
pedido; espaços em volta dele são retirados, inclusive o espaço invisível que uma cópia de planilha
ou de mensagem traz e que o campo de e-mail do navegador não retira sozinho.

**Lista de convites.** E-mail, data de criação ("por você" quando foi a própria pessoa: o contrato
identifica quem emitiu por identificador, e esse é o único nome que a tela pode afirmar), papel e
situação, sempre com palavra além da cor: Pendente (com o dia e a hora do vencimento), Aceito,
Revogado ou Vencido. Um convite pendente que a pessoa pode revogar tem o botão "Revogar", confirmado antes
("O link entregue a … deixa de funcionar agora").

**Recusas e respostas que não chegam.** Nenhuma alteração desta página é repetida pela tela, e
nenhuma dessas rotas aceita chave de idempotência. Por isso:

| Resposta | O que a pessoa lê | O que a tela faz |
|---|---|---|
| `409 organization.last_owner` | "A organização precisa de uma pessoa proprietária" | Lê as listas de novo |
| `409 organization.membership_already_revoked`, `404 organization.member_not_found` | A pessoa já foi removida ou não está entre os membros; nada foi alterado | Idem |
| `409 organization.membership_changed_concurrently` | "Seu papel mudou durante a ação": nada foi alterado | Idem |
| `409 invitation.not_pending`, `404 invitation.not_found` | O convite já foi aceito, revogado ou venceu, ou não está entre os convites; nada foi alterado | Idem |
| `403 authorization.permission_denied` | Texto compartilhado de falta de permissão (seção 5.1) | Idem |
| `429 request.rate_limited` | "Muitas tentativas em pouco tempo", com os segundos a aguardar | Idem |
| `403 tenant.suspended`, `404 tenant.not_found` | O estado da página muda (tabela acima) | Cancela o que está em curso e não pede mais nada à organização |
| Sem resposta, `500` | O que a leitura do estado real mostrou, ou "Não foi possível confirmar o resultado da operação" | Lê o papel em vigor, os convites ou as listas, e nunca envia de novo ([resultado desconhecido](#resultado-desconhecido-r-19)) |
| `503 platform.dependency_unavailable` | "Serviço temporariamente indisponível": nada foi alterado | Lê as listas de novo |
| `401` | O aviso de sessão encerrada (seção 5.3), uma vez | Nada é lido de novo: sem sessão nada mudou e nada pode ser lido. As listas ficam como estavam e o formulário aberto mantém o que foi digitado |

Os textos das recusas dizem o que aconteceu e que nada foi alterado; nenhum afirma que a lista já
foi atualizada, porque o mesmo texto aparece num aviso sobre a página e dentro de um diálogo, e no
diálogo a releitura só acontece quando ele fecha.

Num diálogo de formulário (papel, convite), as regras estão num só lugar
(`openChangeDialog`, hoje em `shared/components/change-dialog.js`, de onde as telas de projetos
também o usam):

- **Enquanto o pedido está em curso, o diálogo não pode ser deixado**: Escape, o clique fora e o
  botão de fechar não fazem nada, e "Cancelar" fica desabilitado. A alteração não pode ser
  chamada de volta, e a resposta aparece nesse diálogo e em nenhum outro lugar. A espera é
  limitada pelo tempo máximo de todo pedido (30 segundos, seção 5.1).
- A recusa libera o diálogo e aparece nele, com o que foi digitado mantido.
- As listas são lidas de novo quando o diálogo fecha, nunca por baixo dele: redesenhar a lista
  tiraria da página o botão que abriu o diálogo, e o foco não teria para onde voltar.

Nas ações confirmadas (remover, revogar) a recusa é um aviso que não some sozinho. Cada botão fica
ocupado enquanto o pedido está em curso, e um segundo acionamento não envia outro pedido. Quando
uma lista é redesenhada e o botão que tinha o foco sai dela, o foco fica na própria lista.

**Um diálogo por acionamento.** O botão que abre um diálogo perde o foco no mesmo instante, antes
de o diálogo aparecer. O fundo escurecido já impede um segundo clique; para o teclado não havia
nada equivalente, e Enter repetido sobre o botão ainda com foco abria um diálogo sobre o outro
(medido no Chromium: três toques, três diálogos, com a armadilha de foco de todos quebrada). A
correção está nos dois componentes de diálogo (`dialog.js` e `confirm-dialog.js`), e vale para
todas as telas. O intervalo em que o diálogo ainda está abrindo tinha outra brecha, pelo Tab,
fechada na seção 3.4.

**Listas e leitor de tela.** As páginas desenham o conteúdo numa região que anuncia o que chega
(`aria-live`), o que é certo para o primeiro conteúdo e errado para uma lista: a cada alteração,
filtro e troca de página, todas as entradas seriam lidas de novo. A lista paginada sai dessa
região (`aria-live="off"`) e diz ela mesma o que importa: o carregamento (um status), a falha (um
alerta) e o que a paginação mudou. Isso foi verificado pela árvore de acessibilidade, e não com um
leitor de tela real (seção 9).

**A vista escolhida do filtro** é marcada por uma borda na cor primária, com mais de 3:1 contra a
trilha e contra a própria superfície; só a diferença de tom entre a opção escolhida e a trilha
(cerca de 1,2:1) seria percebida por pouca gente. Um teste mede esse contraste no navegador.

**Componentes que esta tela acrescentou a `shared/`**, para as próximas usarem:

| Módulo | Responsabilidade |
|---|---|
| `components/dialog.js` | Diálogo com conteúdo da página (`openDialog`): título, troca de conteúdo sem fechar, modo que não fecha por acidente (fixo ou por um período, `setDismissible`), quem abriu perde o foco na hora, e o foco volta a quem abriu ou, se esse elemento saiu da página, ao conteúdo principal |
| `components/fields.js` | Campo de texto e grupo de escolha (rádios com descrição) com rótulo, ajuda e erro ligados por `aria-describedby`, prontos para `bindForm` |
| `components/paged-list.js` | Lista paginada por cursor numa região nomeada e focável: carregamento, vazio, erro com nova tentativa, aviso de lista reiniciada, redesenho que conserva o foco e não é lido em voz alta, e a falha oferecida antes à tela (`onFailure`), que pode assumi-la |
| `components/organization-nav.js` | Navegação entre as seções de uma organização, conforme o papel |
| `components/organization-states.js` | Estados "suspensa" e "não encontrada", e o predicado que reconhece a recusa da própria organização pelo código |
| `utils/permissions.js` | O que cada papel pode pedir nesta tela, espelho da matriz, usado só para decidir o que oferecer |
| `utils/dates.js` | Datas em português a partir do instante da API, com `<time datetime>`, com a hora quando o instante é um limite pelo qual a pessoa age, e sem inventar data para valor inválido |

### 3.4 Projetos (`WEB-07`, primeira parte)

Duas páginas: `/projects?organization=<id>`, com a lista de projetos, o uso do plano e a criação, e
`/project?organization=<id>&project=<id>`, com um projeto, a edição, o arquivamento, os
participantes e o histórico. As tarefas, na mesma página do projeto, estão na seção 3.5. As regras são todas do backend
([projetos](PROJECTS.md), [acesso a projetos](PROJECT_ACCESS.md),
[arquivamento](PROJECT_ARCHIVING.md), [participantes](PROJECT_PARTICIPANTS.md),
[histórico](PROJECT_HISTORY.md), [planos e limites](ENTITLEMENTS.md)); a tela mostra o que o papel da pessoa permite, diz as
consequências antes de cada alteração e trata cada recusa pelo código.

**O que cada papel encontra.** Como na tela de membros, o papel vem da lista de organizações lida
quando a página abriu (`shared/utils/permissions.js`) e decide só o que é oferecido; quem julga
cada pedido é o backend.

| Papel | Lista | Projeto | Participantes | Histórico |
|---|---|---|---|---|
| Proprietário e Administrador | Todos os projetos da organização; criam | Editam e arquivam qualquer um | Adicionam e removem, com os nomes das pessoas | Leem |
| Gestor | Os projetos de que participa; cria | Edita e arquiva os de que participa (os únicos que a API responde a ele) | Idem | Lê o dos projetos de que participa |
| Membro | Os projetos de que participa | Lê | Lê, com os nomes | Não vê a seção, e a página não faz o pedido |
| Leitor | Os projetos de que participa | Lê | Lê pelo final do identificador: a API não responde a lista de pessoas a esse papel (`403`), a página não a pede e uma nota explica | Idem |

A navegação da organização ganhou a seção "Projetos", oferecida a todo papel (a lista atual das
seções está na seção 3.3). Com isso ela deixa de ser omitida para membro e leitor: na página de
membros, que esses papéis não leem, a navegação mostra as seções que eles têm, sem nenhuma marcada
como atual. Organização suspensa e endereço que não é de uma organização da pessoa
continuam sem navegação.

**Lista de projetos.** Nome (um link para a página do projeto), descrição em uma linha, data de
criação e situação escrita por extenso, "Ativo" ou "Arquivado", nunca só pela cor. Vinte e cinco
por página, dos mais recentes aos mais antigos, ativos e arquivados juntos, com a paginação por
cursor do cliente. **Não há filtro por situação nem busca**: o contrato não tem esses parâmetros, e
filtrar só a página carregada esconderia projetos sem avisar (seção 9). O título e o subtítulo
dizem o que a lista contém para o papel ("Projetos da organização" ou "Seus projetos"), e a lista
vazia tem texto próprio para quem cria e para quem só participa. Um item cujo identificador não
tem a forma esperada é escrito sem link: nada além de um identificador vira parte de um endereço.

**Uso do plano.** Um cartão ao lado da lista (acima dela em telas estreitas) com o plano em vigor
e "3 de 5 projetos ativos", em texto e num medidor (`<meter>`, com o mesmo texto para leitor de
tela). Os números são os do backend (`GET /usage`), lidos ao abrir e de novo depois de cada
alteração que pode movê-los; a página não conta nada. O cartão, que também está no dashboard, leva à
página do plano (seção 3.7). O que ele diz embaixo dos números (`usageGuidance`, em
`shared/components/plan-usage.js`):

| Situação | Para quem cria projetos | Para os demais |
|---|---|---|
| Há vaga | Quantas vagas restam e que projeto arquivado não conta | Idem |
| No limite | Para criar outro, arquivar um projeto que não esteja em uso libera a vaga | O limite foi atingido, e arquivar libera a vaga |
| Acima do limite (um período PRO terminou com mais projetos ativos do que o FREE permite) | Nada foi apagado, os projetos existentes continuam funcionando, e as criações voltam quando o número de ativos ficar abaixo do limite | Idem, sem a orientação de arquivar |

No plano FREE, no limite ou acima dele, o cartão acrescenta, **só para o proprietário**, que o PRO
permite até 50 projetos ativos e que a contratação é feita em "Plano e consumo".
Neste cartão, os demais papéis não leem nada sobre o PRO nem sobre contratação, que não cabe a eles; a
comparação dos planos, para todos, está na página do plano.
O cartão não tem botão de contratação: o caminho até ela é um só, a página do plano. Uma falha na
leitura do uso aparece dentro do cartão, com nova tentativa, e nunca substitui a lista.

**Criar.** Um diálogo com nome (até 150 caracteres) e descrição opcional (até 2.000), conferidos
na tela só para uma resposta imediata. **A página nunca decide que uma criação será recusada**: o
limite é imposto pelo backend, sob um lock, no instante da criação, e os números da tela podem
estar velhos. O botão é sempre oferecido a quem cria, e a recusa
`409 entitlements.quota_exceeded` é explicada no diálogo, com o que foi digitado mantido: "O plano
não tem vaga para outro projeto ativo", o que libera uma vaga e o limite do PRO, de 50 projetos
ativos. Sobre o PRO, o proprietário lê onde o contrata; os demais papéis que criam projetos, quem o
contrata. A rota não aceita chave de idempotência; por isso, quando
a resposta de uma criação se perde, o diálogo procura na lista um projeto com o mesmo nome e diz o que
encontrou, com a data e a hora, antes de a pessoa decidir se cria de novo
([resultado desconhecido](#resultado-desconhecido-r-19)). Depois de criar, a lista e o uso são lidos de
novo.

**Página do projeto.** Nome, situação, datas de criação e de atualização, descrição (ou "Este
projeto não tem descrição"), participantes e, para quem pode lê-lo, o histórico. O caminho de volta para a lista fica acima do nome.

| Estado da página | Quando | O que mostra |
|---|---|---|
| Carregando | Até a sessão, as organizações e o projeto chegarem | O esqueleto que já está no documento |
| Conteúdo | O projeto foi lido | O projeto e as suas partes |
| Projeto não encontrado | Endereço sem projeto, com dois, com valor que não é um identificador, ou `404 project.not_found`, ao abrir ou no meio do uso | "Não encontramos este projeto", com o caminho para a lista. É o mesmo estado para projeto inexistente, de outra organização e que o papel não lê, porque a API responde os três do mesmo jeito. A navegação da organização continua: ela ainda existe |
| Suspensa, não encontrada | Como nas outras páginas de uma organização | Os estados compartilhados |
| Erro | O projeto não pôde ser lido | A falha, com nova tentativa e o caminho para a lista |

**Editar, e o que acontece quando outra pessoa alterou antes.** O projeto tem versão. A página
guarda o projeto junto da tag da versão lida, e toda alteração envia essa tag (`If-Match`). A
edição envia **só os campos que a pessoa mudou** (`PATCH` parcial): um campo em que ela não mexeu
nunca sobrescreve o que outra pessoa fez nele. Salvar sem ter mudado nada não envia pedido. Quando
alguém alterou o projeto no intervalo, a API responde `412` e **a alteração não é aplicada**. A
partir daí (`shared/utils/version-merge.js`, funções puras com testes próprios):

1. Tudo o que a pessoa digitou continua nos campos.
2. A página lê a versão atual, e o que está atrás do diálogo passa a mostrá-la.
3. Os campos em que a pessoa não tinha mexido passam a mostrar o valor atual, para que o próximo
   envio não traga um valor velho de volta.
4. Um campo que os dois mudaram, para valores diferentes, é um conflito: o diálogo mantém o que a
   pessoa escreveu e mostra o valor atual abaixo da recusa ("Nome atual", "Descrição atual"), com a frase
   "Salvar de novo substitui a versão atual pelo que você escreveu" e o botão "Usar a versão
   atual", que descarta o que ela escreveu.
5. Só um segundo envio, feito pela pessoa depois de ver isso, substitui o valor da outra pessoa.
   **A página nunca reenvia sozinha.**

A comparação é feita com os valores normalizados como o formulário os normaliza, tanto os da versão
de partida quanto os da atual: o navegador apara um pouco mais do que a API (um espaço não separável
no fim de um texto colado, por exemplo), e, comparado cru, um campo em que ninguém mexeu pareceria
editado e sobrescreveria o que outra pessoa escreveu nele. Os textos dizem "outra pessoa" porque a
API não informa quem alterou; quem edita o mesmo projeto em duas abas lê a mesma frase.

Os casos vizinhos têm texto próprio: os dois chegaram ao mesmo valor ("Não há nada a salvar");
outra pessoa mudou só o que a pessoa não editava; a versão atual não pôde ser lida (a falha é
dita, e o próximo envio encontra o mesmo `412` e volta a este caminho); e o projeto foi arquivado
no intervalo (`409 project.archived`: a página atrás do diálogo passa a somente leitura na hora, e
o diálogo fica aberto com o texto, para a pessoa copiar o que escreveu).

**Arquivar.** Sempre confirmado antes, com a consequência na pergunta: o projeto passa a ser só
para consulta, deixa de contar no limite do plano e **o arquivamento não pode ser desfeito**. O
pedido leva a tag da versão que estava na tela quando a pessoa confirmou. Um `412` nunca é
respondido com outro arquivamento: a página lê a versão atual, diz "O projeto mudou antes do
arquivamento", e a pessoa decide de novo; se o que a outra pessoa fez foi arquivar, a tela diz
isso como fato, e não como falha. Um projeto arquivado não oferece alteração nenhuma, nem ao
proprietário, e traz uma nota que explica.

**Participantes.** A API responde um participante como identificador e data. Os nomes vêm de
outra leitura, a lista de pessoas da organização (`GET /collaborators`), feita por um diretório da
página (`features/projects/people-directory.js`) que lê só até nomear quem está na tela, guarda o
que leu em memória enquanto a página está aberta e tem limite (dez páginas de cem). Os nomes são
uma cortesia sobre uma lista que já está certa: quem o diretório não consegue nomear aparece como
"Pessoa (final 9da4)", e uma linha acima da lista diz por quê quando há motivo (o papel de leitor
não recebe os nomes; a leitura dos nomes falhou). Uma falha dos nomes nunca derruba a lista.

- **Adicionar** é escolher entre as pessoas ativas da organização, num diálogo que continua aberto
  para várias adições seguidas e anuncia o resultado de cada uma. Quem já participa aparece com a
  marca "Já participa" (o diálogo lê os participantes para saber; acima de mil, não marca ninguém,
  e adicionar quem já participa não muda nada). A página só é lida de novo, ao fechar, se algo
  mudou. O diálogo pode ser fechado com uma adição em curso; o desfecho dela, bom ou ruim, aparece
  então na página.
- **Remover** é confirmado antes, com a consequência na pergunta: as tarefas atribuídas à pessoa
  naquele projeto ficam sem responsável, e ela continua na organização. Na própria linha o botão
  se chama "Sair do projeto". Proprietário e administrador que saem continuam lendo o projeto; um
  gestor deixa de vê-lo, a pergunta diz isso, e depois da saída o navegador vai para a lista.

**Histórico (`PRJ-06`).** O último cartão da página conta o que aconteceu com o projeto desde a criação,
uma frase por evento, com autor, data e hora: "Ana Souza criou o projeto", "Você adicionou
Bruno Lima ao projeto". Quem saiu por conta própria "saiu do projeto", e não "retirou a si mesmo". Os
registros vêm da API ([histórico do projeto](PROJECT_HISTORY.md)), e a tela não completa o que eles não
dizem: uma edição aparece como "editou o nome ou a descrição", sem os valores, e quem saiu da organização
aparece pelo final do identificador. Uma ação que a tela não conhece é dita como desconhecida, nunca pelo
código dela; um teste compara as frases com o contrato.

A ordem é do mais antigo ao mais recente, vinte e cinco por página. Depois de uma alteração feita na
página, o histórico relê a página dele que está na tela: com mais de vinte e cinco registros, o novo está
na última, e "Próxima" leva até lá. Uma falha aparece dentro do cartão, com nova tentativa, sem derrubar
o resto. As tarefas têm os próprios eventos, na auditoria.

**Recusas e respostas que não chegam.** Nenhuma alteração destas páginas é repetida pela tela.

| Resposta | O que a pessoa lê | O que a tela faz |
|---|---|---|
| `409 entitlements.quota_exceeded` | "O plano não tem vaga para outro projeto ativo", com o que libera uma vaga | Mantém o diálogo e o que foi digitado; lê a lista e o uso ao fechar |
| `412 project.version_mismatch` | Edição: "O projeto mudou enquanto você editava", com a versão atual. Arquivamento: "O projeto mudou antes do arquivamento" | Lê a versão atual; nunca reenvia |
| `409 project.archived` | "Este projeto está arquivado" | A página passa a somente leitura; o diálogo de adição fecha |
| `400 project.invalid_name`, `project.invalid_description` | O erro no campo, com o que a API não aceita além do tamanho: caracteres de controle e, na descrição, tabulações (comuns num texto colado de uma planilha) | Mantém o diálogo |
| `404 project.member_not_found` | "Esta pessoa não participa mais da organização" | Lê as pessoas de novo, dentro do diálogo |
| `404 project.not_found` | O estado "projeto não encontrado" | Cancela o que está em curso e não pede mais nada do projeto |
| `403 authorization.permission_denied` | "Seu papel não permite esta alteração", com a orientação de atualizar a página | Lê a página de novo |
| `403 tenant.suspended`, `404 tenant.not_found` | O estado da organização | Como na seção 3.3 |
| Sem resposta, `500` | O que a leitura do projeto ou da lista mostrou, ou "Não foi possível confirmar o resultado da operação" | Lê o estado real e nunca envia de novo ([resultado desconhecido](#resultado-desconhecido-r-19)) |
| `401` | O aviso de sessão encerrada (seção 5.3), uma vez | Nada é lido de novo, e o que foi digitado fica |

**Leitor de tela.** O nome, a situação, as datas e a descrição ficam na região da página que anuncia
o conteúdo; por isso só são reescritos quando a versão do projeto mudou, e a descrição só quando é
outra. O cartão de uso, redesenhado depois de cada alteração, fica fora do anúncio, como as listas
(seção 3.3). Não foi verificado com leitor de tela (`WEB-11`).

**Tab enquanto um diálogo abre.** O Bootstrap só prende o foco dentro de um diálogo quando a
abertura termina (cerca de 450 ms). Nesse intervalo, Tab seguido de Enter percorria a página atrás
do fundo escurecido e acionava outro controle: medido no Chromium na página do projeto, Enter em
"Adicionar participantes", Tab e Enter abriam a pergunta "Sair do projeto?" sobre o primeiro
diálogo. O defeito já existia na `main`, nos diálogos da tela de membros. A correção está na
camada compartilhada (`shared/components/modal-opening.js`): Tab fica retido, na fase de captura
do documento, do pedido de abertura até o diálogo estar na tela, e é liberado também se a abertura
for cancelada. Vale para os três modais do projeto (`dialog.js`, `confirm-dialog.js` e o aviso de
sessão), tem testes de módulo e três de navegador (`keyboard.spec.js`), e é complementar à regra
"um diálogo por acionamento" da seção 3.3.

**O que esta entrega acrescentou a `shared/`**, parte dele extraído da tela de membros, que passou
a usar os mesmos módulos:

| Módulo | Responsabilidade |
|---|---|
| `components/change-dialog.js` | As duas formas de pedir uma alteração: o botão de um item de lista (`attempt`, que só relata a falha depois de liberar o botão) e o formulário num diálogo (`openChangeDialog`, com as regras da seção 3.3) |
| `components/organization-page-host.js` | O que as partes de uma página pedem à página: reler tudo, relatar uma falha, e a reação única a uma recusa que encerra o que a página pode mostrar (organização suspensa ou não encontrada, ou a saída própria da página, como o projeto que sumiu) |
| `components/modal-opening.js` | A retenção de Tab enquanto um modal abre |
| `components/focus-return.js` | Para onde vai o foco quando um diálogo fecha: o controle que o abriu ou, se ele saiu da página, foi escondido ou desabilitado no meio, o conteúdo principal. Usado pelos dois tipos de diálogo |
| `components/person-entry.js` | O item de uma pessoa numa lista (avatar, nome, a marca "Você", detalhes e ações), igual em membros, participantes e pessoas que podem ser adicionadas |
| `components/meta-line.js` | A linha de detalhes de um item de lista, com as datas escritas para a pessoa e guardadas para a máquina |
| `components/fields.js` | Ganhou o campo de texto longo (`textAreaField`) |
| `api/resource-path.js` | O caminho de um recurso a partir de um identificador recebido: o que não tem a forma de um identificador nunca vira segmento de caminho |
| `utils/version-merge.js` | O que acontece com um formulário quando o recurso mudou no intervalo: campos adotados, conflitos e o que um `PATCH` parcial envia |
| `utils/permissions.js`, `utils/app-routes.js` | As regras por papel e os endereços das duas páginas |

### 3.5 Tarefas (`WEB-07`, segunda parte)

As tarefas ficam dentro da página do projeto, entre a descrição e os participantes, e não numa
página própria: quem abre um projeto quer ver o trabalho, e a resposta para "o que está atrasado e
quem está com o quê" não pode custar outra navegação. As regras são do backend
([tarefas](TASKS.md)); a tela mostra o que o papel permite, nunca oferece uma mudança que o ciclo de
vida recusa e trata cada recusa pelo código. Nada mudou no backend nesta entrega.

**Quadro e lista.** Duas formas de ver as mesmas tarefas, com os mesmos botões e o mesmo diálogo.

| | Quadro | Lista |
|---|---|---|
| Abre por padrão | A partir de 992 px, onde as cinco colunas cabem | Abaixo disso |
| Organização | Uma coluna por situação: A fazer, Em andamento, Bloqueadas, Concluídas e Canceladas | Das mais recentes às mais antigas, com a situação escrita em cada item |
| Paginação | Cada coluna é uma lista própria, lida com o filtro de situação da API, dez por página | Vinte e cinco por página |
| Filtros | Responsável | Responsável e situação |
| Mudar a situação | Botão do cartão, diálogo ou arrastar o cartão | Botão do item ou diálogo |

O quadro lê cada coluna em separado porque a alternativa, ler uma página de tarefas e reparti-la,
mostraria a primeira página do projeto como se fosse o projeto inteiro: um projeto com muitas tarefas
concluídas teria "A fazer" vazia. O número ao lado do nome da coluna é quantas tarefas a primeira
página trouxe, com "+" quando há mais; a API não informa total, e a tela não inventa um. Onde as
colunas não cabem, o quadro rola dentro de si mesmo e a página não.

**Filtros no endereço.** A forma de ver, o responsável e a situação ficam no endereço (`view`,
`assignee`, `status`): recarregar mantém, um link leva a escolha a outra pessoa, e duas abas veem o
mesmo projeto de dois jeitos. "Minhas tarefas" é escrita como `assignee=me`, e não com o
identificador: o link significa as tarefas de quem o abre. O endereço é entrada como qualquer
outra: o que não é um valor conhecido, ou não tem a forma do identificador de uma pessoa, conta como
ausente e nunca chega a um pedido. **Não há filtro
de atrasadas nem de "sem responsável"**, porque a API não tem (seção 9).

**O que cada papel faz.**

| Papel | Tarefas |
|---|---|
| Proprietário, Administrador e Gestor | Criam, editam, atribuem e mudam a situação de qualquer uma |
| Membro | Muda a situação das tarefas atribuídas a ele, e só isso; uma nota acima das tarefas explica |
| Leitor | Só lê, e vê cada responsável pelo final do identificador (seção 3.4) |
| Qualquer papel, num projeto arquivado | Só lê |

**Mudar a situação.** O cartão oferece só o passo mais comum, num clique; o diálogo da tarefa, todos
os que o ciclo de vida permite.

| Situação | No cartão | No diálogo |
|---|---|---|
| A fazer | Iniciar | Iniciar, Cancelar tarefa |
| Em andamento | Concluir | Concluir, Bloquear, Voltar para A fazer, Cancelar tarefa |
| Bloqueada | Retomar | Retomar, Concluir, Cancelar tarefa |
| Concluída | Reabrir | Reabrir |
| Cancelada | — | — |

- Uma mudança envia a situação e nada mais: nunca sobrescreve o título, o responsável ou o que
  outra pessoa editou ao mesmo tempo.
- Cancelar é a única mudança sem volta, e por isso é a única confirmada antes. No diálogo, a pergunta
  aparece no próprio diálogo; um segundo por cima quebraria a retenção do foco dos dois.
- Depois de uma mudança, só as colunas envolvidas são lidas de novo. Até que elas estejam desenhadas,
  o cartão continua ocupado e não aceita outro pedido, nem pelo botão nem arrastando: ele ainda
  mostra a situação que a tarefa já deixou. O aviso da mudança é anunciado; as colunas relidas, não.
- **Arrastar é um extra para quem usa mouse**, e nunca o único caminho: o gesto do navegador não
  existe no teclado, e os navegadores diferem em iniciá-lo pelo toque. Só aceitam o cartão as colunas
  para as quais o ciclo de vida permite ir, destacadas enquanto ele está no ar. Soltar chama a mesma
  função do botão, com a mesma confirmação antes de um cancelamento; soltar em outro lugar não faz
  nada.

**A tarefa mudou antes do pedido.** Um item da lista não traz versão. Por isso o botão do cartão e o
gesto de arrastar leem a tarefa primeiro, comparam a situação dela com a que está na tela e só então
enviam a alteração, com a tag dessa leitura (`If-Match`). Sem essa comparação, "Iniciar" num cartão
desatualizado de uma tarefa já concluída seria aceito pelo backend como reabertura, porque de
`DONE` se vai para `IN_PROGRESS`. Quando a situação já é outra, a tela não altera nada, diz "A tarefa
mudou antes do seu pedido", com a situação atual, e mostra a tarefa onde ela está. Se a situação já é
a pedida, o aviso é "Não havia nada a mudar": pode ter sido a própria pessoa, em outra aba ou numa
tentativa que ficou sem resposta, e a tela não atribui a mudança a ninguém. No diálogo a
comparação é pela versão que ele mostrou; se ele encontra uma tarefa mais nova do que a da lista, as
tarefas são lidas de novo quando ele fecha. O `409 task.invalid_transition` recebe o mesmo tratamento:
o backend julga a transição antes da versão, e a causa, para a pessoa, é a mesma.

**Editar.** Título, descrição, responsável e prazo; a situação fica de fora, para que corrigir um
título nunca conclua uma tarefa. O conflito de versão é o da edição de projeto (seção 3.4), agora num
componente comum (`shared/components/edit-dialog.js`): o que foi digitado fica, a versão atual aparece
no mesmo diálogo, e só um segundo envio, feito pela pessoa, a substitui. Uma mudança fora dos campos
do formulário também é dita: quem corrige o título precisa saber que a tarefa foi cancelada nesse
meio-tempo.

**Criar.** A tarefa nasce em "A fazer". A rota não aceita chave de idempotência; quando a resposta de
uma criação se perde, o diálogo procura entre as tarefas da própria pessoa uma com o mesmo título, como
na criação de projeto ([resultado desconhecido](#resultado-desconhecido-r-19)). Pelo mesmo motivo, um diálogo que está fechando não aceita mais nada: durante
os 150 ms da animação, um segundo clique ou Enter criaria a segunda tarefa. A regra está no componente
comum (`shared/components/dialog.js`) e protege também a criação de projeto. Quando os filtros em uso escondem a tarefa recém-criada, o aviso de sucesso
diz isso.

**Responsável.** As opções são os participantes do projeto que não são leitores. A lista de
participantes não informa papel, então a tela cruza duas leituras (participantes e membros). O
formulário não espera por elas: abre na hora, com "Sem responsável" e quem responde pela tarefa hoje,
e as demais pessoas entram em seguida. Se a leitura falha, o campo mantém o responsável como está, diz
por quê, e o resto da tarefa pode ser salvo. Quem responde pela tarefa continua entre as opções mesmo
que hoje não pudesse ser escolhido: sem isso, o campo mostraria outro valor e salvar o título trocaria
o responsável em silêncio.

**Prazo e atraso.** O prazo é um dia do calendário, sem hora nem fuso. "Atrasada" é calculado na tela:
o dia passou, no calendário de quem olha, e a tarefa está em A fazer, Em andamento ou Bloqueada. No
próprio dia do prazo ela ainda não está atrasada. A conta nunca converte o dia num instante, o que o
deslocaria para a véspera a oeste de Greenwich; os testes rodam em São Paulo, UTC e Auckland.

**Recusas próprias das tarefas** (as demais são as da seção 3.4):

| Resposta | O que a pessoa lê | O que a tela faz |
|---|---|---|
| `412 task.version_mismatch`, `409 task.invalid_transition` | "A tarefa mudou antes do seu pedido", com a situação atual; na edição, "A tarefa mudou enquanto você editava" | Mostra a versão atual; nunca reenvia |
| `422 task.assignee_not_participant`, `task.assignee_not_eligible` | O motivo, no campo do responsável | Mantém o diálogo e o que foi digitado |
| `422 task.assignee_not_eligible` ao reabrir | "O responsável não pode receber esta tarefa de volta": quem a concluiu é hoje leitor | Nada é alterado; o texto diz que outro responsável, ou nenhum, precisa ser definido antes |
| `400 task.invalid_title`, `task.invalid_description`, `task.invalid_due_date` | O erro no campo | Mantém o diálogo |
| `404 task.not_found` | "Não encontramos esta tarefa" | Ao abrir a tarefa, explica no diálogo; numa alteração, lê também a página de novo |
| `409 project.archived` | "Este projeto está arquivado" | Fecha o diálogo de detalhes, e a página passa a somente leitura |

A recusa de uma alteração pedida num diálogo aparece nele, com o código de suporte quando há um, e a página inteira
é lida de novo quando ele fecha, nunca por baixo dele: o papel da pessoa ou a situação do projeto pode
ter mudado.

**Alvos de toque.** Em telas de toque, o título de cada tarefa e o botão "Fechar" dos diálogos têm ao
menos 44 px. O "Fechar" era menor em todos os diálogos do produto desde a primeira entrega; a correção
está no tema compartilhado e vale para todos.

**O que esta entrega acrescentou a `shared/`:**

| Módulo | Responsabilidade |
|---|---|
| `components/edit-dialog.js` | A edição de um recurso com versão num diálogo, com o tratamento do `412`. Extraído da página do projeto, que passou a usá-lo |
| `components/dialog.js` | Um diálogo que começou a fechar não recebe mais clique nem tecla |
| `components/busy-button.js` | Ganhou `holdUntilRedrawn`: o botão que já agiu fica ocupado até a tela mostrar o resultado, sem perder o foco |
| `components/fields.js` | Ganhou o campo de escolha (`selectField`) |
| `api/organization-members.js` | A leitura da lista de membros, que as telas de membros e de tarefas usam |
| `utils/cancellation.js` | Ganhou `unlessAborted`: deixar de esperar uma leitura compartilhada sem cancelá-la para os outros |
| `utils/identifiers.js` | Ganhou `isIdentityId`: a forma do identificador de uma pessoa, que a API exige no filtro de responsável |
| `utils/dates.js` | Ganhou as regras de um dia do calendário: escrever, comparar com hoje, nunca converter em instante |
| `utils/permissions.js` | Ganhou as duas regras de tarefas: quem as administra e quem muda a situação |

### 3.6 Dashboard da organização (`WEB-05`)

A página de uma organização (`/overview?organization=<id>`) passou a ser o dashboard dela. O endereço
não mudou: é para lá que o login, a criação de uma organização e o aceite de um convite já levavam. Os
números vêm da rota agregada criada nesta entrega ([resumo da organização](ORGANIZATION_SUMMARY.md)); o
consumo do plano e as atividades, das rotas que já existiam.

**Quem encontra o quê.** O papel vem da lista de organizações lida quando a página abriu e decide só o
que é pedido e oferecido. Quem decide o que é respondido é o backend.

| Parte | Proprietário e Administrador | Gestor | Membro | Leitor |
|---|---|---|---|---|
| Projetos ativos, tarefas pendentes e atrasadas, andamento | De toda a organização | Dos projetos de que participa | Idem | Idem |
| Membros ativos | Sim, com o caminho para a lista | Sim, com o caminho para a lista | Só o número | Não aparece: a API responde `null` |
| Uso do plano | Sim | Sim | Sim | Sim |
| Atividades recentes | Sim | O cartão não existe, e a rota não é chamada | Idem | Idem |
| Atalhos | "Convidar pessoa" e "Novo projeto" | "Novo projeto" | "Ver seus projetos" | "Ver seus projetos" |

**Os números.** Nenhum é inventado, e a página só soma números da mesma resposta: "Tarefas pendentes" é
a fazer, em andamento e bloqueadas juntas. O texto evita três leituras erradas:

- *O tamanho da organização.* Para quem lê só os próprios projetos, a região se chama "Números dos seus
  projetos" e a nota diz "De que você participa", para "2 projetos ativos" não passar pelo total.
- *Atrasadas somadas às pendentes.* A atrasada já está entre as pendentes, e a nota diz isso.
- *Projeto terminado que parece incompleto.* Tarefas canceladas ficam fora do andamento, e a nota diz
  quantas foram.

Só as tarefas de projetos ativos contam ([motivo](ORGANIZATION_SUMMARY.md)). O dia que decide o que está
atrasado é o da pessoa, enviado em cada leitura, o mesmo que marca "Atrasada" na tela de tarefas. Uma
resposta sem um dos números é tratada como falha de leitura, nunca como um cartão com zero.

**Um gráfico, e só um.** O andamento é uma pergunta sobre a parte de um todo, e por isso é uma barra
dividida pelas quatro situações, com a lista dos números ao lado. O resto é número e fica como número. A
barra é decorativa para o leitor de tela, porque a lista diz o mesmo. Uma situação sem tarefa não é
desenhada, então duas cores quaisquer podem encostar: cada par se distingue nas três formas de daltonismo,
e cada cor tem ao menos 3:1 contra o fundo. Um teste repete as duas medições sobre os tokens a cada
execução. O cinza de "A fazer" é a única cor sem croma, de propósito: é o que ainda não começou.

**Primeiro acesso.** Uma organização recém-criada não tem o que contar. No lugar de zeros, a página
mostra "Primeiros passos": criar um projeto, convidar pessoas e escrever as primeiras tarefas. Cada passo
é marcado pelos números que o backend responde à pessoa, e não por algo guardado no navegador: ela
encontra o mesmo em qualquer aparelho. O gestor não vê o convite, que não cabe ao papel dele. O cartão sai
sozinho a partir da primeira tarefa ou do primeiro projeto arquivado. Como o gestor lê só os projetos de
que participa, sem participar de nenhum ele encontra os passos mesmo numa organização em andamento, e o
primeiro diz a quem pedir para entrar no projeto que já existe. Quem não cria projetos e ainda não
participa de nenhum lê a quem pedir.

**Atividades recentes.** Os oito últimos eventos da trilha de auditoria, em frases ("Ana Souza arquivou
um projeto"). A trilha não guarda nome de projeto, de tarefa nem de pessoa convidada
([auditoria](AUDIT.md)), e a tela não finge conhecê-los: o evento leva ao projeto quando o identifica. Uma
ação que a interface ainda não conhece é dita como desconhecida, sem mostrar o código; um teste compara os
textos com o catálogo do contrato. Remover uma pessoa grava também um evento por tarefa que ficou sem
responsável, por projeto e por convite; eles aparecem um a um e podem ocupar o cartão inteiro. O link do cartão
leva ao histórico completo, com filtros (seção 3.8).

**Atalhos.** São links para a página dona da ação, com uma marca no endereço (`new=1`). Ela abre o
diálogo de criação, lê a marca uma vez e a retira do endereço: recarregar ou voltar não abre de novo. A
marca é uma dica que qualquer pessoa pode digitar, e por isso só abre um formulário que a pessoa já
poderia abrir; nada é criado sem confirmação. O atalho nunca é desabilitado pelo uso do plano: só o
backend sabe se há vaga no instante da criação.

**Cada parte tem a sua vida.** As três leituras saem juntas e não esperam umas pelas outras. Uma falha
aparece no lugar dela, com nova tentativa só daquela parte. Isso vale também para a sessão que terminou: a
pessoa entra de novo em outra aba, volta, e cada parte que não foi lida tem o seu "Tentar novamente". A
página não lê sozinha: aberta de um dia para o outro, mostra os números de quando foi aberta. A exceção é a
notícia sobre a página inteira
(organização suspensa ou que deixou de ser da pessoa): a primeira parte que a recebe troca a página toda.

**O que saiu.** A nota "Em construção" da página e a leitura `GET /organizations/{id}`: nome, situação e
papel já vêm na lista de organizações, que toda página interna lê. Os textos da landing não mudaram,
porque nunca citaram o dashboard entre as telas que faltam.

**O que esta entrega acrescentou a `shared/`:**

| Módulo | Responsabilidade |
|---|---|
| `components/loaded-region.js` | Uma região que lê os próprios dados (`createLoadedRegion`): carregamento, conteúdo, erro com nova tentativa, resposta antiga descartada, foco conservado no redesenho |
| `components/plan-usage.js` | O cartão "Uso do plano", que era da página de projetos e agora serve às duas |
| `components/share-bar.js` | A barra dividida em partes de um todo, com a lista equivalente |
| `api/plan-usage-api.js` | A leitura de `GET /usage`, que estava na API de projetos |
| `utils/audit-events.js` | As frases dos eventos de auditoria, que a página da auditoria também usa, e como se escreve o nome de uma pessoa da trilha, que o histórico do projeto usa também |
| `utils/task-statuses.js` | Os nomes das situações de uma tarefa, que estavam na tela de tarefas |
| `utils/app-routes.js` | Ganhou a marca de criação (`NEW_MARK`) e a leitura única de uma marca (`takeAddressMark`) |
| `utils/permissions.js` | Ganhou as duas regras do dashboard: quem lê a trilha e quem lê todos os projetos |

### 3.7 Plano e consumo (`WEB-08`)

A página `/plan?organization=<id>` responde a quatro perguntas: qual plano está em vigor e até quando,
quanto dele está em uso, o que cada plano oferece e quem contrata o PRO. Ela só lê. Usa as duas rotas que
o backend já publicava ([planos e limites](ENTITLEMENTS.md), seção 3.4), sem nenhuma mudança nelas, e,
para o proprietário, a do histórico de pagamentos (seção 3.11).

**Quem encontra o quê.** Todo papel lê a página, como na [matriz](../product/ACCESS_CONTROL_MATRIX.md):
quem tem uma criação recusada por falta de vaga precisa conseguir ver por quê. "Plano" é uma seção da
navegação da organização para todos, e o cartão "Uso do plano" das páginas de projetos e do dashboard
leva até ela.

| Parte | Proprietário | Demais papéis |
|---|---|---|
| Plano em vigor, período e consumo | Sim | Sim |
| Comparação FREE e PRO | Sim | Sim |
| Contratação do PRO | "Contratar o PRO", que leva à página de contratação. Com um PRO em vigor, até quando ele vai e que uma nova contratação só é possível depois | Lê que quem contrata é o proprietário |
| Histórico de pagamentos | Sim | Não aparece, e a rota não é chamada |
| Quando não há vaga | Que arquivar um projeto libera uma | Gestor e administrador leem o mesmo; membro e leitor, que o arquivamento libera, sem a orientação de fazê-lo |

**Plano em vigor.** O FREE não tem prazo, e a página diz isso. O PRO mostra o início e o fim com a hora,
porque o limite volta ao do FREE naquele instante, e não no fim do dia. Ela diz também que não há
renovação automática e que projetos, dados e histórico são preservados no fim do período.

**Consumo.** Três números da mesma resposta (limite, em uso, vagas disponíveis), um medidor que os repete
e o que a situação significa. O limite conta os projetos da organização inteira. Quem lê só os projetos
de que participa vê uma lista menor, e por isso o número diz "Na organização inteira". Acima do limite, o
excesso é escrito, e o texto diz que nada foi apagado e o que devolve as criações.

**As duas leituras precisam concordar.** O plano e o período vêm de uma rota, e o consumo de outra. Um
período PRO que termina entre as duas respostas faria a página mostrar "PRO" ao lado do limite do FREE.
Quando os planos das duas respostas diferem, ou falta parte de uma delas, a região mostra a falha de
leitura e oferece "Tentar novamente"; a segunda leitura encontra as duas do mesmo lado do fim do período.
A página não lê de novo sozinha, como em qualquer outra leitura (seção 5.1).

**Comparação.** É uma tabela, porque compara as mesmas condições dos dois planos: projetos ativos, preço,
pagamento, validade e o que acontece no fim. Ela não espera o backend e continua na tela quando o plano em
vigor não pôde ser lido; só não marca qual dos dois é o atual. A marca é um selo com texto, e não só a cor
da coluna. Em 360 px as três colunas cabem sem rolagem e sem quebrar palavra ao meio.

**O caminho para contratar.** "Contratar o PRO" só aparece para o proprietário, sem PRO em vigor e com o
plano lido: enquanto não se sabe qual está em vigor, não se oferece contratar outro. Não há botão
desabilitado para os demais papéis, que leem a quem recorrer. Todos leem que o valor é o definido para a
homologação e que nenhum dinheiro real é cobrado nesta versão. Nenhuma ação da página, nem o endereço dela,
ativa um plano.

**De onde vêm os números da oferta.** O limite em vigor vem sempre do backend. O que cada plano oferece
(limites, preço e período) está escrito uma vez nos scripts, em `shared/utils/plans.js`, porque a API não
publica o catálogo. Os testes prendem as cópias, da landing até o banco:

| Cópia | Conferida contra | Onde |
|---|---|---|
| Limites, preço e período escritos na landing, que é estática | `plans.js` | `tests/unit/product-facts.test.js` |
| Limites, preço e período do FREE e do PRO em `plans.js` | O catálogo gravado no banco, lido pela role de runtime | `PlanCatalogIntegrationTest`, no gate do backend |
| Limite do FREE na tela | O que a aplicação real responde para uma organização FREE | `tests/e2e/runtime/plan.spec.js` |

**O que esta entrega acrescentou a `shared/`:**

| Módulo | Responsabilidade |
|---|---|
| `utils/plans.js` | O que cada plano oferece, em um só lugar |
| `utils/money.js` | Centavos escritos em reais (`formatReais`). Só aceita número inteiro: um valor quebrado é defeito de quem chama, e arredondá-lo na tela o esconderia |
| `components/stat-tiles.js` | Os números em destaque, que eram do dashboard e agora servem às duas páginas |
| `components/plan-usage.js` | Passou a expor o medidor e o texto de cada situação, para o cartão e para esta página dizerem o mesmo, e ganhou o link para ela |
| `utils/app-routes.js` | Ganhou `planAddress` |
| `components/detail-list.js` | Um par "o que é" e "valor" (`detailItem`). Estava escrito em quatro lugares |
| `api/error-messages.js` | A falha inesperada só pede o código de suporte quando há um na tela |
| `styles/layout.css` | O nome da organização acima do título quebra quando não tem espaço. Um nome longo sem espaço alargava as páginas de membros, projetos e projeto |

### 3.8 Auditoria (`WEB-10`)

A página `/audit?organization=<id>` mostra o que foi feito na organização, por quem, em quê e quando, do
mais recente ao mais antigo. Ela só lê: usa a rota de consulta do `AUD-03`
([auditoria](AUDIT.md), seção 5), sem nenhuma mudança nela, e nada na página nem na API altera ou apaga
um evento.

**Quem encontra o quê.** Só proprietário e administrador leem a trilha, como na
[matriz](../product/ACCESS_CONTROL_MATRIX.md). Os demais papéis não têm a seção na navegação. Quem digita
o endereço, ou segue um link recebido, lê de quem é a página, qual é o seu papel e o caminho de volta, e
nenhum pedido sai para a API só para ser recusado. Se o papel muda com a página aberta, a leitura seguinte é
recusada pelo backend, e a recusa aparece no lugar da lista.

**Um evento.** Uma frase com a pessoa e a ação ("Ana Souza arquivou um projeto"), o item, a data com a
hora e, numa troca de papel, os dois papéis. As frases são as do dashboard (`utils/audit-events.js`). A
trilha guarda identificadores e nenhum nome, e a página não finge o contrário:

| O item é | Como aparece | Por quê |
|---|---|---|
| Uma pessoa (membro, participante) | Pelo nome atual, lido da lista de pessoas da organização | É quem ela é hoje. Quem saiu aparece pelo final do identificador |
| Um projeto, uma tarefa ou um convite | Pelo tipo e pelo final do identificador ("Projeto (final 3f10)") | O histórico não guarda os nomes deles, e a página diz isso. Quando o evento identifica um projeto, há um link para ele |
| De um tipo ou de uma ação que a interface ainda não conhece | "Tipo de item que esta tela ainda não conhece" | O código nunca vai para a tela. O que o backend passar a registrar só aparece com nome depois de alguém decidir como |

O que é financeiro não chega até aqui: os eventos de pagamento são gravados, mas a consulta geral nunca os
devolve ([auditoria](AUDIT.md), seção 5.1). A última linha é a segunda proteção: um tipo novo não seria mostrado
em detalhe por acidente.

**Filtros.** Recurso, ação e período. A lista de ações segue o recurso escolhido, porque no catálogo cada
ação pertence a um tipo só: a tela nunca oferece um par que não encontraria nada. Um teste compara os
filtros com o contrato, ação por ação.

- *Valem quando a pessoa clica em "Filtrar"*, e não a cada mudança: uma data digitada passa por outras
  datas no caminho, e um período são dois campos.
- *Os dias são os da pessoa.* A API recebe instantes; a página envia do começo do primeiro dia ao fim do
  último, incluído, no fuso de quem consulta. Num dia de mudança de horário ele tem 23 ou 25 horas, e o
  fim é o começo do dia seguinte.
- *Ficam no endereço.* Recarregar mantém a escolha, e o link leva outra pessoa que lê a trilha ao mesmo
  recorte. O endereço é entrada como outra qualquer: o que não é um valor conhecido vale como ausente e
  nunca vira parte de um pedido.
- *Uma data pela metade* é apontada no campo. O navegador a entrega como vazia, e a lista ignoraria o
  filtro sem avisar.

**O histórico de um item.** Cada evento leva aos demais do mesmo item: o que aconteceu com aquele projeto,
aquela tarefa ou aquele convite. Uma nota diz qual é o item e o que o recorte cobre, porque um item pode
ter eventos relacionados sob outro tipo (os participantes e as tarefas de um projeto têm os próprios).
O histórico de um membro são as mudanças de papel e a saída, e não o que a pessoa fez: a API não filtra
por autor (seção 9).

**Páginas.** Vinte e cinco eventos por vez, com "Anterior" e "Próxima" (seção 5.2). Um cursor só vale para
os filtros com que foi emitido; trocar o filtro cria outra lista, e a resposta atrasada da anterior é
descartada.

### 3.9 Configurações (`WEB-10`)

A página `/settings?organization=<id>` mostra os dados que identificam a organização (nome,
identificador, situação, o papel de quem lê e o código que as integrações usam no caminho dos pedidos) e
permite alterar o único que muda: o nome.

| Papel | O que encontra |
|---|---|
| Proprietário | Os dados e o botão "Alterar nome" |
| Administrador | Os mesmos dados, sem o botão. A página diz quem altera |
| Gestor, membro e leitor | A seção não aparece na navegação. Pelo endereço, a página diz de quem ela é; nome e identificador estão na visão geral |

O papel que decide o botão é o da última resposta sobre a organização, e não o de quando a página abriu.

**Alteração do nome.** Usa o `GET` e o `PATCH` do `ORG-03`
([espaço de trabalho](ORGANIZATION_WORKSPACE.md), seção 4) e o mesmo diálogo de edição com versão do
projeto e da tarefa (seções 3.4 e 3.5):

| Situação | O que acontece |
|---|---|
| Outra pessoa alterou o nome antes (`412`) | O que foi digitado fica, o nome atual aparece no próprio diálogo, e só um segundo envio, decidido pela pessoa, o substitui |
| A pessoa deixou de ser proprietária no intervalo | O backend julga a permissão antes da versão e responde `403`. O diálogo diz que o papel não permite a ação e guarda o que foi digitado; ao fechá-lo, a página lê a organização de novo, e o botão e as seções da navegação acompanham o papel atual |
| Mesmo nome, ou só espaços a mais | A tela diz que nada mudou e não envia o pedido |
| Nome com mais de 150 caracteres | O campo diz que passou do limite, e nada é cortado em silêncio. A contagem é a do backend: depois de normalizar os espaços, e um símbolo vale um caractere |
| Nome recusado pela API | O erro aparece no campo, com o que foi digitado |
| A resposta se perdeu | A organização é lida de novo. Se já tem o nome enviado, a alteração é dada como feita; se está na versão que a pessoa abriu, o diálogo diz que o nome não foi salvo até agora; se está em outra, mostra o nome atual sem atribuir a mudança a ninguém |

Salvo o nome, ele muda em todos os lugares da página (título, cabeçalho, seletor e dados) sem recarregar,
e a alteração aparece na auditoria. O nome em si não vai para a trilha.

**O que as duas páginas acrescentaram a `shared/`:**

| Módulo | Responsabilidade |
|---|---|
| `api/audit-trail.js` | A leitura da trilha, com filtros e cursor. O dashboard passou a usá-la para os oito últimos eventos |
| `api/people-directory.js`, `api/organization-collaborators.js` | Os nomes das pessoas de uma organização, que eram da página do projeto |
| `components/role-without-access.js` | O estado de uma página que o papel da pessoa não abre |
| `components/organization-status.js` | O selo da situação de uma organização |
| `components/organization-nav.js` | Ganhou as duas seções. No telefone a linha rola de lado, e a seção aberta fica sempre à vista: a linha é posicionada ao ser desenhada e de novo quando a fonte chega, porque os nomes mudam de largura |
| `components/loaded-region.js` | Uma região pode receber um valor já lido (`show`), sem pedir de novo |
| `utils/names.js` | Como um nome é normalizado, igual ao que o backend faz |
| `utils/dates.js` | O começo e o fim de um dia do calendário, no fuso da pessoa (`calendarDayBounds`) |
| `utils/app-routes.js`, `utils/permissions.js` | Os dois endereços e quem abre cada página |
| `styles/bootstrap-theme.css` | A borda de um campo recusado ou aceito, que o tema apagava em todos os formulários: só o texto e um ícone pequeno diziam qual campo estava errado, e o ícone cobria o botão do calendário |
| `styles/components.css` | Links dentro de um cartão com 44 px de altura no toque |

E a visão geral ganhou o link "Ver o histórico completo", no cartão de atividades recentes.

### 3.10 Páginas de erro (`WEB-10`, segunda parte)

Antes desta entrega, três momentos deixavam a pessoa diante de um documento JSON: o login que o
provedor de identidade não concluiu, um endereço que não existe e uma aplicação que não pode atender.
Agora cada um tem uma página, com o próximo passo.

| Página | Quando aparece | O que a pessoa pode fazer |
|---|---|---|
| "Página não encontrada" | Endereço que não existe, ou que não é uma página | "Ir para o início" (`/home`, que encaminha quem tem sessão e leva os demais à entrada) |
| "Não foi possível concluir a entrada" | Login cancelado, recusado, vencido ou interrompido, provedor de identidade fora do ar na volta, e sessão que venceu | "Entrar novamente", que começa um login novo, ou "Ir para o início": quem já tinha entrado continua com a sessão |
| "O Nexus não conseguiu atender agora" | Pedidos demais em pouco tempo (`429`), banco fora, defeito (`5xx`) | Aguardar e atualizar a página, ou "Ir para o início" |

**O que cada uma não diz.** O motivo. A aplicação responde do mesmo jeito a um endereço que não existe e
a um que a pessoa não pode abrir, e recusa um login sem explicar por quê; uma página que desse o motivo
desfaria as duas proteções. As duas últimas mostram um código de suporte, que é o identificador de
correlação da resposta e localiza a ocorrência no log. A primeira não mostra: um endereço errado não é
caso de suporte.

**Como funcionam.** Não têm endereço próprio nem script. São o corpo da resposta que recusou o pedido,
com o status de sempre (`401`, `404`, `429`, `503`), e o endereço que a pessoa abriu continua na barra.

**Por que a página de indisponibilidade pede para atualizar, e não oferece um botão.** O endereço aberto
pode ser um convite (`/invitation#token=…`), e o trecho depois do `#` é o próprio convite. Um link para
"o mesmo endereço" descarta esse trecho, e a pessoa cairia na tela de convite incompleto; atualizar a
página o preserva. Pelo mesmo motivo ela é a única página sem o link "Ir para o conteúdo", que
escreveria `#main` no lugar do convite: antes do conteúdo há um link só, o da marca.

A escolha entre página e JSON é do backend, pelo que o pedido diz que quer receber; os scripts da
interface e as integrações continuam recebendo o mesmo JSON ([catálogo de erros](../api/ERROR_CATALOG.md),
seção 1).

O ícone fica no próprio HTML, e não num arquivo: quando o limite de pedidos também recusa os arquivos de
estilo, a página continua legível, só com texto e links. Isso foi conferido no navegador contra a
aplicação real, com o limite de produção esgotado.

| Peça | Onde |
|---|---|
| Os três documentos | `frontend/*.html`, declarados em `PAGES` (`vite.config.js`) |
| Lista fechada dos documentos e leitura na subida | `ErrorPage` e `ErrorPages` (backend, `bootstrap/web`) |
| Escolha do formato e da página | `ProblemRepresentation` e `BrowserNavigation` (backend, `bootstrap/error`) |
| O código de suporte | A marca `{{supportCode}}` no HTML, trocada pelo backend no envio. É o único texto que o servidor escreve num documento da interface |

### 3.11 Contratação e pagamentos (`WEB-09`)

A página `/checkout?organization=<id>` contrata o PRO e acompanha a cobrança até o desfecho. Só o
proprietário a usa; os demais papéis leem de quem ela é, e nenhuma rota financeira é chamada por eles.
**Nada nela ativa um plano**: ela mostra o que o backend confirmou com o provedor
([pagamentos](PAYMENTS.md)).

| Estado | Quando | O que mostra |
|---|---|---|
| Contratação | Nenhum PRO em vigor e nenhuma cobrança em aberto | Resumo, meio de pagamento, documento de quem paga e envio. Se a última contratação não deu certo, como ela terminou |
| Acompanhamento | Há uma cobrança em aberto, desta visita ou de outra | A situação dela e o que fazer |
| Em vigor | Já existe um período PRO | Até quando ele vai |
| Indisponível | Nenhum meio de pagamento no ambiente | Que não há o que contratar agora |
| Sem acesso, suspensa, não encontrada | Como nas outras páginas de uma organização | Idem |

**O ambiente vem antes de qualquer campo.** A API diz se o provedor é o simulado ou o de testes do
PagBank, e a página abre com um aviso correspondente: ninguém deve descobrir depois de digitar um cartão
verdadeiro que ali não se usa um. Nenhum texto manda pagar o código em um banco.

**Só aparece o meio que se pode usar agora.** A lista vem de `GET /payment-options`. Um meio que o produto
prevê e o ambiente não oferece não é mostrado nem desabilitado. Com o PagBank são o Pix e o cartão
de crédito à vista e, onde ele for ligado, o de débito. O provedor simulado oferece também o débito, sem
3DS, e nenhum dos cartões dele pede dados de cartão.

**Pix.** O QR Code é desenhado na própria página a partir do código Copia e Cola (`uqr`). A imagem pronta
que o provedor oferece não é usada: pedi-la contaria a um servidor de fora quem está pagando e quando, e a
política de conteúdo não permite. A tela mostra o código com o botão de copiar, a hora em que ele vence e
a contagem regressiva, pela hora do servidor. No fim do prazo o código sai da tela, e a situação vira
"Conferindo o pagamento": quem pagou no último minuto pode estar certo, e só a consulta ao provedor
responde.

**Cartão de crédito.** A página cifra o cartão no navegador com a biblioteca oficial do PagBank e a chave
pública que a API informou; o Nexus recebe só o texto cifrado e o nome impresso. A biblioteca só é pedida
quando a pessoa escolhe o cartão, e sem ela não há compra com cartão: não existe um caminho que envie o
cartão em claro. Trocar de meio retira da página os campos do cartão, e o código de segurança é apagado depois
de cada envio. Número, validade, código e documento não entram em endereço, armazenamento do navegador,
mensagem de erro nem registro.

**Cartão de débito** (`PAY-09`). O banco confirma quem está com o cartão antes de qualquer cobrança (3DS).
Para isso a página pede também e-mail, celular e endereço de cobrança, que vão dela para a biblioteca do
PagBank e não passam pelo Nexus. Ao enviar, um quadro toma o lugar do formulário: mudar o cartão ou o meio
no meio do caminho confirmaria uma compra e enviaria outra. Quando o banco quer falar com a pessoa, a
página diz o que vai acontecer, e é ela que abre a janela dele. Só depois vem a compra, com o identificador
que a confirmação devolveu.

Desistir é sempre possível e não deixa pagamento nenhum em aberto. Antes de a janela do banco abrir, o
formulário volta como estava, sem o código de segurança; depois, a página é recarregada, porque a
biblioteca não oferece como fechar o que abriu. Cartão sem débito pela internet, banco fora do ar e tempo
esgotado têm cada um a sua mensagem, e todos devolvem a escolha do meio.

**O que recarregar mantém.** O meio escolhido fica no endereço (`&method=CREDIT_CARD`): quem recarrega,
ou vai ao plano e volta pelo navegador, encontra o mesmo meio. Trocar de meio não cria uma entrada no
histórico do navegador. O resto do formulário não é guardado em lugar nenhum e volta vazio, porque são o
documento e o cartão de quem paga.

**Acompanhar e retomar.** A página pergunta à API com espera crescente, de 5 a 30 segundos, só enquanto
está à vista, e na hora em que a pessoa volta a ela. A cobrança em aberto vem do histórico, e não do
endereço nem da memória da página: recarregar, fechar o navegador ou abrir em outro aparelho retoma do
mesmo ponto. A tela só é redesenhada quando algo mudou, para o foco e o leitor de tela ficarem onde
estavam.

**Trocar de meio.** O PagBank não documenta como cancelar um Pix ainda não pago, e com duas cobranças
abertas a pessoa poderia pagar as duas. A tela explica a espera, de cerca de 32 minutos no total, em vez
de oferecer um botão que não teria efeito (`R-20`).

**Resposta perdida.** O envio leva uma `Idempotency-Key`, a mesma enquanto o plano e o meio forem os
mesmos, e a página nunca envia de novo sozinha. Ela lê o histórico: se a cobrança existe, passa a
acompanhá-la; se não, diz que não sabe e deixa a decisão com a pessoa. Repetir com a mesma chave não cria
outra cobrança.

**Histórico.** A página do plano ganhou, para o proprietário, o cartão "Pagamentos": o que foi cobrado,
por qual meio, quando e como terminou. O que a situação sozinha esconderia vem por extenso: um valor que
chegou fora do prazo e não ativou o PRO, um pagamento em duplicidade, uma devolução. O código do Pix não
está no histórico; uma cobrança em aberto tem ali o caminho até a tela que a acompanha.

| Módulo | O que faz |
|---|---|
| `features/checkout/checkout-page.js` | Escolhe o estado da página |
| `features/checkout/purchase-form.js`, `payer-document.js` | O formulário, o envio e as recusas; a conferência do CPF e do CNPJ, inclusive o alfanumérico |
| `features/checkout/card-fields.js`, `card-data.js`, `card-library.js` | Os campos do cartão, a conferência deles e a biblioteca que os cifra e fala com o banco |
| `features/checkout/cardholder-fields.js`, `cardholder-data.js` | Os dados que o banco pede no débito, e a conferência deles |
| `features/checkout/card-authentication.js` | O quadro da confirmação do banco, com a desistência e o prazo |
| `features/checkout/payment-tracking.js`, `pix-qr-code.js` | O acompanhamento e o desenho do QR Code |
| `features/plan/payment-history.js` | O histórico, na página do plano |
| `shared/api/payments-api.js`, `subscription-api.js` | As rotas financeiras e a da assinatura |
| `shared/utils/payments.js` | O nome, o tom e a explicação de cada situação, iguais nas duas páginas |
| `shared/utils/server-clock.js` | A hora do servidor, pela diferença medida em uma resposta |
| `shared/components/copy-field.js` | Um valor com botão de copiar |

### 3.12 Movimento

As animações da interface ficam em um arquivo só (`shared/styles/motion.css`), e as transições de um
componente entre dois estados (ponteiro, foco, escolha) ficam com ele. São CSS nativo: nenhuma
biblioteca de animação entrou no projeto.

| O que se move | Quando |
|---|---|
| As partes de uma página interna sobem um pouco ao substituir o esqueleto | Na chegada da página, em um terço de segundo. Uma lista relida depois não se anima de novo |
| As medidas (andamento das tarefas, uso do plano) crescem até o valor | Na chegada. O número ao lado já é o final desde o início |
| O cartão de uma tarefa ganha um anel que se abre e some, no lugar novo dela | Quando a tarefa muda de situação; em verde, quando é concluída |
| O sinal de um pagamento confirmado e o de um código copiado | Quando o resultado chega |
| Avisos, menus e diálogos | Ao abrir |
| Os blocos da landing | Ao entrarem na tela, uma vez (`revealOnScroll`, em `entry-page.js`). Sem script, ou sem suporte a `IntersectionObserver`, aparecem prontos |

Regras:

- **Responde a algo que aconteceu.** Nada se move só para chamar atenção. Só os sinais de espera (o
  indicador de carregamento e o esqueleto de uma lista) se repetem, e param quando a espera acaba.
- **Não atrasa ninguém.** O conteúdo já está no lugar e já aceita clique e teclado enquanto a animação
  acontece. Duas ideias foram testadas e retiradas por isso: o botão que encolhe ao ser pressionado
  perdia cliques, e a transição entre documentos era interrompida pelo navegador, com um erro no
  console.
- **Só `transform` e `opacity`** (ou `translate`), que o navegador compõe sem refazer o layout.
- **Termina no estilo normal do elemento.** Se a animação não rodar, o que se vê é o estado final.
- **Quem pediu menos movimento ao sistema não recebe nenhum.** O bloco de `prefers-reduced-motion` é o
  único lugar da interface com `!important`: o seletor universal tem peso zero, e sem ele qualquer
  classe com animação própria venceria a preferência da pessoa. Um teste de navegador confere.

### 3.13 Tela de login (Keycloak)

A senha é pedida pelo provedor de identidade, em um endereço dele. Para a pessoa, é a mesma entrada: a
página usa o tema `nexus`, com a marca, as cores, as fontes e os textos do produto, em português.

- **Onde fica:** `infra/keycloak/themes/nexus/login/`. O Compose monta a pasta no contêiner, só para
  leitura, e o realm escolhe o tema (`loginTheme`) e o idioma (`pt-BR`, o único).
- **Nenhum modelo de página é copiado.** O tema herda o `keycloak.v2` da própria versão do Keycloak e
  acrescenta uma folha de estilo, textos e imagens. Formulário, mensagens, proteções e correções de
  segurança continuam vindo do provedor, e uma atualização dele não encontra uma cópia antiga de
  página para trás.
- **Nenhum script e nada de fora.** Fontes e imagens saem do próprio tema.
- **Os valores são os do Design System.** O tema não consegue importar `tokens.css`, que é de outra
  aplicação; ele repete só os que usa, e `login-theme.test.js` falha se um deles ficar diferente do
  original, se aparecer uma cor fora dos tokens, se a marca ou as fontes deixarem de ser as mesmas, ou se
  um modelo de página entrar na pasta.
- **Conferida na página real:** um cenário do projeto `runtime` abre a tela servida pelo Keycloak do
  Compose e confere idioma, título, foco, fontes carregadas, nenhum arquivo recusado e acessibilidade.
  A tela que confirma a saída foi conferida à parte e tem uma violação que vem do modelo do Keycloak: o
  botão traz `tabindex="7"`. Há um controle só na página, então a ordem do teclado não muda.

## 4. Como a aplicação entrega a interface

O jar não contém a interface e a imagem não contém Node.js. O build do frontend (`dist/`) é
copiado para `/application/web/` na imagem, e a aplicação o encontra por `nexus.web.root`
(`NEXUS_WEB_ROOT`), obrigatório e sem valor padrão fora do perfil `dev`.

| Aspecto | Comportamento | Onde |
|---|---|---|
| Catálogo | Lista fechada de páginas: endereço e arquivo. O que não está na lista não é servido, mesmo que exista no build | `StaticPage` |
| Páginas | Lidas uma vez na subida e servidas da memória, com `ETag` forte e `Cache-Control: no-cache`: o navegador revalida sempre e recebe `304` quando nada mudou | `StaticPageHandler` |
| Arquivos | `/assets/**`, com nome que traz o hash do conteúdo: `Cache-Control: max-age=31536000, public, immutable` | `WebFrontendConfiguration` |
| Compressão | gzip só para `text/css`, `text/javascript` e `image/svg+xml`. Nenhum tipo JSON: resposta de API nunca é comprimida, para que o tamanho do corpo não revele o que ele carrega | `application.yaml` |
| Páginas de erro | Lidas na subida e enviadas da memória, como corpo de uma recusa, nunca por um endereço: pedir `/unavailable.html` responde como qualquer endereço que não existe | `ErrorPages` |
| Integridade | A aplicação recusa subir se uma página do catálogo ou uma página de erro não existe, ou se uma delas referencia um arquivo de `/assets/` que não está no build | `BuiltInterface` |
| Segurança | Cadeia própria, só `GET` e `HEAD`, sem credencial, sem sessão e sem cookie; limite de taxa por endereço | `HttpSecurityConfiguration` |
| Depois do login | O navegador chega em `/home`, destino fixo: nenhum parâmetro da requisição escolhe para onde ir. É a página que encaminha a pessoa, para um de três caminhos fixos da própria origem (seção 3.2) | `HttpSecurityConfiguration` |

Política de conteúdo dos documentos (`PageResponseHeaders`), enviada também nos arquivos e nos
erros dessa cadeia:

```
default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; font-src 'self';
connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'
```

Sem `unsafe-inline`, sem `unsafe-eval`, sem curinga e sem nenhuma outra origem. O servidor de
desenvolvimento do Vite envia o mesmo texto (`frontend/content-security-policy.js`), e
`PageContentSecurityPolicyTest` reprova o build se os dois divergirem: uma página escrita em
desenvolvimento já roda sob a política de produção. As respostas da API continuam com a política
mais restrita de sempre (`default-src 'none'`). `Permissions-Policy` e `Cross-Origin-Opener-Policy`
ficam para `WEB-11`.

**A exceção da página de contratação** (`GOV-20`). Quem cifra o cartão é a biblioteca oficial do
PagBank, servida do endereço dele. `/checkout` recebe a política acima com um acréscimo em
`script-src`, e mais nada:

```
script-src 'self' https://assets.pagseguro.com.br/checkout-sdk-js/rc/dist/browser/pagseguro.min.js
```

- **É um arquivo, e não o host.** Outro script do mesmo endereço é bloqueado pelo navegador.
- **Depende do provedor em uso.** O adaptador do provedor declara se precisa de uma biblioteca
  (`ProviderCardLibrary`). Com o provedor simulado, `/checkout` recebe a política de todas as páginas.
- **Vale só para esse endereço.** As outras páginas, os arquivos e os erros não mudam.
- O servidor de desenvolvimento e o `vite preview` enviam sempre a versão com a exceção em `/checkout`,
  para os testes de navegador exercitarem o cartão; o espelho é conferido pelo mesmo
  `PageContentSecurityPolicyTest`, e o smoke confere na imagem a que corresponde ao provedor em uso.

**Com o débito ligado, essa política só relata.** A confirmação do banco abre quadros, scripts e envios em
endereços que ninguém publica, e impor a política impediria de descobrir quais são. `/checkout` passa a
recebê-la em `Content-Security-Policy-Report-Only`, e o navegador escreve no console o que teria recusado.
Seguem impostos `object-src 'none'`, `frame-ancestors 'none'` e `base-uri 'none'`. É um modo de observação,
para o sandbox: o débito vem desligado, e o que for visto decide a política definitiva (`GOV-22`).

O que a página **não** é: controle de acesso. Os documentos das páginas internas são públicos e
não têm dado algum; quem não tem sessão recebe `401` da API e é levado à entrada. O servidor
ignora a query string e nunca recebe o fragmento: `?organization=` e `#token=` são lidos só pelo
script, e o que eles nomeiam é julgado pela API a cada requisição. Esconder um botão é experiência
de uso; a autorização continua toda no backend.

## 5. Integração com o backend

Tudo o que as telas pedem passa por `shared/api` (`WEB-02`). Nenhum token OAuth chega ao
JavaScript: a sessão é um cookie `HttpOnly`, e nada é gravado em `localStorage` ou
`sessionStorage`.

| Módulo | Responsabilidade |
|---|---|
| `http-client.js` | `send`, `request`, `requestVersioned` e `withQuery`: mesma origem, `credentials: 'same-origin'`, token CSRF em toda mutação e nunca em `GET`/`HEAD`, limite de tempo, cancelamento, `If-Match`, `Idempotency-Key`, resposta sem corpo (`204`, `HEAD`) como `null`, falha sempre como `ApiError`, aviso de sessão perdida (`onSessionLost`) |
| `csrf.js` | Lê o cookie `XSRF-TOKEN` e nomeia o cabeçalho `X-XSRF-TOKEN`, os mesmos do backend |
| `problem.js` | Converte Problem Details (RFC 9457) em `ApiError` com `status`, `code`, `detail`, `details`, `correlationId`, `retryAfterSeconds` e `outcomeUnknown`; sem resposta, tempo esgotado, resposta inesperada e recusa sem corpo têm códigos próprios do cliente (`client.*`). Dois valores de uma resposta chegam à tela, cada um conferido antes: o `correlationId`, como código de suporte, só no formato que o backend emite (8 a 64 caracteres, [catálogo de erros](../api/ERROR_CATALOG.md)); e a espera de `Retry-After`, só como número de segundos |
| `error-messages.js` | O texto que a pessoa lê, escolhido só por `code` e `status`. Nada do que o servidor escreveu vai para a tela |
| `organization-scope.js` | Requisições de uma organização, e só dela; fechado quando a pessoa sai da organização |
| `cursor-pager.js` | Primeira página, próxima e anterior de uma lista paginada por cursor |
| `idempotency.js` | Uma chave de idempotência por intenção da pessoa, e não por requisição |
| `session-api.js` | `readSession` (entrou, não entrou, sessão expirada), `signOut`, e o destino de saída no provedor, aceito só se for `http(s)`. A sessão traz o nome gravado no login (`displayName`, ou nulo), sempre escrito como texto |
| `organizations-api.js` | `listMyOrganizations` e `createOrganization` (com a chave de idempotência). Uma lista fora do contrato é falha, nunca "nenhuma organização" nem uma lista mais curta: a diferença decide se a pessoa é mandada criar uma |
| `resource-path.js` | O caminho de um recurso montado com um identificador recebido (`resourcePath`): o que não tem a forma de um identificador nunca vira segmento de caminho, e a requisição não sai |
| `shared/utils/app-routes.js` | Os endereços das páginas internas, a organização e o projeto que um endereço nomeia (`overviewAddress`, `projectAddress`, `organizationInAddress`, `projectInAddress`) |
| `shared/utils/version-merge.js` | O que fazer com um formulário quando o recurso mudou no intervalo (`mergeWithCurrent`) e o que um `PATCH` parcial envia (`changedFields`); funções puras, sem DOM e sem rede |
| `shared/utils/identifiers.js` | A forma de um identificador de organização (UUID v4), a que o backend aceita; usada pelo escopo, pelos endereços e pela lista |
| `shared/utils/roles.js` | Os cinco papéis em português e o que cada um permite, com as mesmas frases da landing (um teste compara). Código desconhecido vira "Participante", nunca o código cru nem um papel conhecido |
| `organization-members.js` | `listMembers` (pelo escopo), com o papel de cada pessoa; usada pela tela de membros e pela escolha do responsável de uma tarefa |
| `plan-usage-api.js` | `readUsage` (pelo escopo): o plano em vigor e o seu uso, para o cartão das páginas de projetos e do dashboard e para a página do plano; `isUsage`, que recusa uma resposta incompleta |
| `shared/utils/cancellation.js` | Só a operação mais recente entrega resultado (`createLatestOnly`); união de sinais de cancelamento; deixar de esperar uma leitura sem cancelá-la para os outros (`unlessAborted`) |

### 5.1 Regras do cliente

| Regra | Como é cumprida | Por quê |
|---|---|---|
| Nada é repetido sozinho | Nenhuma requisição é reenviada pelo cliente, nem leitura. Única exceção: depois de `403 auth.csrf_rejected` a sessão é lida de novo (o que emite o token atual) e a mesma requisição é enviada mais uma vez | A recusa de CSRF acontece num filtro, antes de qualquer controller: a alteração não foi executada, então repetir não a aplica duas vezes. Em qualquer outro caso, só a pessoa sabe se ainda quer a ação |
| Alteração sem veredito | `ApiError.outcomeUnknown` é verdadeiro quando uma alteração termina sem resposta, com falha do servidor ou com sucesso ilegível. A tela lê o estado real e diz o que encontrou; nada é enviado de novo por ela ([resultado desconhecido](#resultado-desconhecido-r-19)). A exceção é o `503 platform.dependency_unavailable` da própria aplicação: é um veredito, e a pessoa pode repetir | Uma recusa (`4xx`) é um veredito: nada foi feito. Sem resposta, a alteração pode ter sido gravada. O contrato define o `503` da aplicação, em toda operação, como "nada foi alterado e o pedido pode ser repetido" (a transação não abriu ou foi desfeita), e desde o `R-19` a dúvida tem código próprio, `500 platform.outcome_unknown`; um `503` escrito por algo na frente da aplicação não traz esse código e continua sem veredito |
| Espera limitada | 30 s por requisição (`DEFAULT_TIMEOUT_MS`), contados desde a obtenção do token CSRF até o fim da leitura do corpo | O servidor desiste muito antes (8 s de instrução no banco, 3 s por conexão); o limite existe para a conexão que emudece |
| Cancelamento | Toda chamada aceita `signal`. Quem cancelou recebe o próprio cancelamento, nunca um erro de rede. `createLatestOnly` cancela a tarefa anterior e garante que ela não entregue resultado, mesmo que a resposta já tenha chegado | Busca, filtro e troca de página: a resposta de uma pergunta que ninguém mais faz não pode sobrescrever a atual |
| Versão (`ETag` e `If-Match`) | `requestVersioned` devolve `{ value, etag }` e recusa resposta sem `ETag` forte; `ifMatch` só aceita uma tag forte, só em alteração, e a envia como recebeu | A API responde `412` a uma versão antiga e `428` à falta dela; a tag nunca é montada nem editada no navegador |
| Idempotência | `createIdempotentIntent()`: mesma chave enquanto o conteúdo é o mesmo, chave nova quando a pessoa edita, intenção encerrada na confirmação. Chaves só em memória. Um formulário que envia a chave declara `safeToRepeat`, e só então a alteração sem veredito é descrita como segura para repetir, sem alterar os dados e sem sair da página (o que manteria a chave). Hoje, só a criação de organização | A resposta se perde, a pessoa envia de novo, e a segunda requisição precisa da chave da primeira; conteúdo diferente com a mesma chave é recusado pela API |
| Destino | Só caminhos da própria origem, conferidos pelo endereço que o navegador resolve, e não pela grafia | `//host`, `/\host` e caminhos com tabulação começam com barra e vão para outro host, para onde iria o token CSRF |

Tratamento por status, com o texto compartilhado (uma tela pode trocar o texto de um código que
conhece melhor):

| Resposta | O que a pessoa lê | Tentar de novo | Código de suporte |
|---|---|---|---|
| Sem resposta, tempo esgotado | "Sem conexão com o servidor" / "O servidor demorou para responder" | Sim, em leitura | Não |
| `400` | "Não foi possível processar o pedido"; com `details`, o erro aparece em cada campo | Não | Não |
| `401` | A página inteira reage com o aviso de sessão encerrada (seção 5.3); o formulário que falhou não mostra erro próprio e mantém o conteúdo, e a região que não carregou diz isso sem se anunciar de novo (uma lista, "Sua sessão terminou"; um cartão, que aquela parte não pôde ser lida). Numa página que não observa a sessão, formulário e região se anunciam, porque ninguém mais o faria | Sim, numa região: a sessão volta quando a pessoa entra em outra aba | Não |
| `403` | "Você não tem permissão para isso" (`tenant.suspended`: "Organização suspensa") | Não | Não |
| `404` | "Não encontramos este item", sem distinguir o que não existe do que não é da pessoa, como a API | Não | Não |
| `409` | "A ação não pôde ser concluída", sem presumir a causa; a tela nomeia a causa pelo código | Não | Não |
| `412` | "Alguém alterou este item antes de você" | Não | Não |
| `413` | "Conteúdo grande demais" | Não | Não |
| `422` | "A ação não é permitida neste momento" | Não | Não |
| `428` | "Atualize a página" | Não | Não |
| `429` | "Muitas tentativas em pouco tempo", com a espera que o servidor informou em `Retry-After` | Sim | Não |
| `503` | "Serviço temporariamente indisponível" | Sim, também em alteração, quando a resposta é a da aplicação (`platform.dependency_unavailable`) | Sim |
| Outro `5xx` ou resposta fora do contrato | "Algo deu errado do nosso lado" | Sim, em leitura | Sim, quando existe; sem ele, o texto não o menciona |
| Alteração sem veredito | "Não foi possível confirmar o resultado da operação", com a orientação de consultar a situação atual. A tela troca o texto pelo que a leitura do estado real mostrar | Não; a leitura pode ser refeita por "Verificar de novo" | Sim, quando existe |
| Alteração sem veredito, enviada com chave de idempotência | O mesmo título, com a orientação de enviar de novo sem alterar os dados | Sim: a pessoa envia o formulário de novo | Sim, quando existe |

Uma recusa a `HEAD` não tem corpo, e portanto não tem código: ela é descrita pelo status, com os
textos da tabela (`client.refusal_without_body`), em vez de cair em "resposta fora do contrato".

#### Resultado desconhecido (`R-19`)

Uma alteração pode ser confirmada no servidor e a resposta se perder: a conexão caiu, o tempo esgotou, ou
a própria aplicação não recebeu do banco a confirmação do `COMMIT` (`500 platform.outcome_unknown`,
[catálogo de erros](../api/ERROR_CATALOG.md), seção 3). Um sucesso ilegível, inclusive um `200` ou `201`
sem corpo, é o mesmo caso. A tela então não sabe se algo mudou, e segue cinco regras:

1. **Não afirma** que algo mudou nem que nada mudou.
2. **Não envia de novo.** A única coisa que ela repete é a leitura, que não altera nada.
3. **Lê o estado real**, com prazo de 10 s (`readRealState`, em `shared/api/unknown-outcome.js`), e diz o
   que ele mostra.
4. **Mantém o que foi digitado** e diz se repetir aquela operação é seguro.
5. **Não esquece a dúvida.** Uma recusa que venha depois não a apaga, porque fala do segundo pedido e
   não do primeiro: entra como uma linha a mais ("O novo pedido não foi aceito"), e o código de suporte
   continua a ser o do pedido sem resposta. Só um sucesso, uma prova pela leitura ou fechar o diálogo
   a encerra.

| Operação | O que a tela lê | Quando a leitura prova | Quando não prova |
|---|---|---|---|
| Criar organização | As organizações da pessoa | Há uma nova com o identificador pedido, que é único: segue como um sucesso | Orienta a enviar de novo sem alterar os dados: a mesma `Idempotency-Key` devolve a organização já criada. Com dados diferentes, confere a primeira antes de enviar |
| Alterar organização, projeto ou tarefa | O recurso | A versão atual tem tudo o que foi **enviado**, mesmo que o formulário já tenha outra coisa: segue como um sucesso | Está na versão aberta: "não foi salva até agora". Está em outra: mostra o que mudou, sem dizer quem mudou, que pode ter sido a própria pessoa. Repetir é seguro: a versão é conferida |
| Mudar a situação de uma tarefa | A tarefa | Está na situação pedida: segue como um sucesso | Diz que a situação pode ter mudado ou não. Repetir é seguro: a versão é conferida |
| Arquivar projeto | O projeto, com o botão ainda ocupado | Está arquivado: segue como um sucesso | "Não foi arquivado até agora". Repetir é seguro |
| Criar projeto | Os 100 projetos mais recentes | Nada é provado: um projeto com o mesmo nome é mostrado com data e hora, e a pessoa decide | Diz que ele ainda não aparece. **Repetir pode criar um segundo** |
| Criar tarefa | As 100 tarefas mais recentes do projeto | Idem, só entre as tarefas da própria pessoa | Idem |
| Criar convite | Os 100 convites mais recentes | Há um convite pendente para o e-mail, mas o link se perdeu com a resposta: a tela orienta a revogar e criar outro | Repetir é seguro: o segundo é recusado |
| Alterar papel | O papel em vigor da pessoa | É o papel enviado, e ainda o escolhido: segue como um sucesso | É o de antes: "não foi alterado até agora". É outro: diz qual é, sem dizer quem o mudou. Repetir é seguro |
| Aceitar convite | As organizações da pessoa | Nada é provado: havendo exatamente uma nova, a página diz que a pessoa já participa dela e oferece abri-la | Repetir é seguro: um convite só é usado uma vez |
| Remover membro, revogar convite, incluir ou retirar participante | As listas da página | A lista mostra | Um aviso pede para conferir na lista. Repetir é seguro |
| Sair | Nada | — | Diz que a sessão pode continuar ativa e mantém o botão |

"Até agora" é parte do texto de propósito: o pedido ainda pode estar a caminho do servidor quando a
leitura termina. Quando nem a leitura funciona, o formulário oferece "Verificar de novo", que só lê. A
contratação do PRO segue a mesma regra pela `Idempotency-Key` (seção 3.11;
[pagamentos](PAYMENTS.md), seção 2.2).

### 5.2 Organização, listas e versões

- **Escopo de organização.** Uma tela não escreve `/organizations/{id}`: recebe um escopo
  (`createOrganizationScope`), criado com o identificador que o endereço da página nomeia
  (`organizationInAddress`, seção 3.2), e pede `/projects` ou `/members` a ele. O identificador é
  fixado na criação e precisa ser um UUID v4 (`shared/utils/identifiers.js`); o recurso
  pedido tem de continuar, depois de resolvido pelo navegador, dentro do caminho da organização
  (`/../outra-organização/...`, variantes codificadas e barra invertida são recusadas antes de sair
  uma requisição). Ao sair da organização, `close()` cancela o que está em curso e nenhuma resposta
  é entregue depois, nem a que já tinha chegado: o dado da organização anterior nunca é desenhado
  na atual. Isso não é controle de acesso; o backend resolve a organização da rota contra a
  membership ativa em toda requisição
  ([resolução de tenant](TENANT_ACCESS_RESOLUTION.md)).
- **Listas.** `createCursorPager` guarda em memória os cursores das páginas visitadas, o que
  permite "Anterior" sem que a API tenha esse conceito. As telas o usam por `pagedList`
  (`shared/components/paged-list.js`), que acrescenta os estados da lista; as de membros e de
  convites são as primeiras (seção 3.3). Só o movimento mais recente conta. Cursor
  recusado pela API (`400 *.invalid_cursor`) faz a lista voltar à primeira página uma vez, e a
  página informa (`restarted`) para a tela dizer por quê. Página vazia depois de uma remoção vira a
  página anterior.
- **Versões.** A leitura devolve a tag junto do valor; a alteração a envia. Em `412`, a tela
  preserva o que foi digitado, mostra a versão atual e só substitui o que outra pessoa fez num
  segundo envio, decidido pela pessoa (o projeto, seção 3.4, a tarefa, seção 3.5, e o nome da
  organização, seção 3.9, pelo mesmo componente); o cliente nunca reenvia com a tag nova por conta própria.

### 5.3 Sessão encerrada

A sessão termina sozinha depois de 30 minutos sem requisição ou 8 horas depois do login
([sessão do navegador](../security/BROWSER_SESSION.md)). A pessoa descobre quando age: a requisição
responde `401`. Levar o navegador à entrada nesse momento jogaria fora o que ela digitou.

1. O cliente avisa quem se registrou em `onSessionLost`. A consulta de sessão e a saída não
   avisam: nelas o `401` é resposta esperada.
2. `watchSession` mostra um aviso, um só por mais que várias requisições falhem, que oferece
   entrar em outra aba (`rel="noopener"`) ou ir para a página de entrada. Com a página livre, o
   aviso é um diálogo. Se existe um diálogo ou um painel lateral aberto ou ainda abrindo (o
   formulário que falhou pode estar nele, e o `401` pode ser do que o painel carrega ao abrir), o
   aviso é desenhado dentro dele: o Bootstrap não suporta um modal sobre outro (o segundo toma a
   armadilha de foco do primeiro e não a devolve), e assim o que a pessoa digitou continua à
   vista. As sobreposições são acompanhadas pelos eventos do Bootstrap, porque a classe que marca
   uma delas como aberta só aparece no fim da transição. O aviso fica antes do corpo da
   sobreposição, nunca dentro: o corpo é o que a tela redesenha, e um aviso apagado por um
   redesenho deixaria os `401` seguintes sem aviso nenhum. Se mesmo assim o aviso sair da página
   sem ter sido fechado, o próximo `401` desenha outro.
3. Toda vez que a pessoa volta para a aba, com ou sem aviso na tela, a sessão é lida de novo.
   Mesma identidade: o aviso, se houver, some e a página continua como estava. Outra identidade
   (computador compartilhado): a aba mostra dados de quem saiu e vai imediatamente para o início,
   que carrega para quem está logado. A conferência não depende do aviso porque a pessoa pode
   fechá-lo e ir embora, e outra pessoa pode entrar por outra aba sem que esta página veja um
   `401`; dali em diante, tudo o que a página enviasse sairia em nome da outra pessoa. Se a pessoa
   sai e volta enquanto uma leitura ainda está em curso, a sessão é lida mais uma vez quando a
   primeira termina: quem entrou nesse intervalo não está na resposta que já vinha a caminho. Os
   dois eventos com que o navegador informa um mesmo retorno (janela com foco, aba visível) valem
   uma leitura só.
4. Nada é repetido automaticamente depois do login: a requisição que falhou pode ter sido uma
   alteração, e só a pessoa sabe se ainda a quer.
5. A pessoa é avisada uma vez. O cliente marca o erro (`sessionLossAnnounced`) quando entregou o
   `401` a um observador, e um formulário só fica em silêncio nesse caso.
6. O foco volta para onde a pessoa estava. O controle é lembrado enquanto o foco se move, e não
   lido na chegada do `401`: o botão que enviou o formulário está desabilitado nesse momento, e o
   navegador já tirou o foco dele (medido no Chromium: o elemento ativo passa a ser o `body` em um
   quadro, sem evento de entrada de foco). Pelo mesmo motivo o botão ocupado retoma o foco quando
   é liberado. Fechado o aviso dentro de uma sobreposição, o foco fica nela, e nunca atrás dela.

A leitura do item 3 é uma requisição como outra qualquer: com sessão, conta como atividade para o
limite de 30 minutos e entra no orçamento de requisições da pessoa (uma por retorno à aba, e mais
uma quando o retorno acontece durante uma leitura em curso, contra 300 de rajada e 20 por
segundo); sem sessão, entra no orçamento anônimo do endereço (60 de rajada e 120 por minuto;
[limites de requisição](../security/RATE_LIMITING.md)). Ela só acontece quando
alguém volta para a aba; uma aba em segundo plano não mantém a sessão viva.

<table>
  <tr>
    <td width="68%" valign="top"><img src="../assets/screenshots/web-session-ended.light.png" alt="Aviso de sessão encerrada como diálogo sobre a página de referência, em 1440 px: título 'Sua sessão terminou', a explicação de que entrar em uma nova aba preserva o que foi feito na página, e os botões 'Ir para a página de entrada' e 'Entrar em nova aba'."><br><sub>Página livre: o aviso é um diálogo.</sub></td>
    <td width="32%" valign="top"><img src="../assets/screenshots/web-session-ended-inside-dialog-mobile.light.png" alt="O mesmo aviso em 390 px, desenhado como alerta dentro de um diálogo 'Novo projeto' que já estava aberto: o campo 'Nome do projeto' continua preenchido com 'Portal do fornecedor' logo abaixo do aviso, e os botões Cancelar e Criar projeto continuam disponíveis."><br><sub>Diálogo já aberto (390 px): o aviso entra nele, e o que foi digitado continua à vista.</sub></td>
  </tr>
</table>

Uma alteração que termina sem confirmação é dita como tal, sem afirmar que algo mudou ou não
([resultado desconhecido](#resultado-desconhecido-r-19)):

<img src="../assets/screenshots/web-form-unknown-outcome.light.png" width="760" alt="Formulário da página de referência depois de um envio sem resposta: alerta 'Não foi possível confirmar o resultado da operação', com o texto 'Não recebemos a confirmação do servidor: a alteração pode ter sido salva ou não. Consulte a situação atual antes de tentar novamente.', e o campo 'Nome do projeto' ainda preenchido com 'Atlas'.">

As três capturas são da página de referência do Design System, com respostas simuladas; a origem
está na [política de capturas](../assets/screenshots/README.md).

O fluxo foi exercitado de ponta a ponta contra o Keycloak real (seção 7). A saída encerra a sessão
local pela API e depois leva o navegador ao provedor de identidade, que pede confirmação.

## 6. Desenvolvimento

Node.js 22 (versão em `frontend/.nvmrc`; `engines` recusa outra linha), npm com lockfile
versionado e versões exatas.

| Objetivo | Comando (em `frontend/`) |
|---|---|
| Instalar exatamente o que o lockfile registra | `npm ci` |
| Servidor de desenvolvimento em `http://localhost:5173`, com a API encaminhada para o backend em `NEXUS_BACKEND_URL` (padrão `http://localhost:8080`) | `npm run dev` |
| Lint de JavaScript, CSS e HTML e conferência de formatação | `npm run lint` |
| Testes de módulos | `npm test` |
| Build de produção em `dist/` | `npm run build` |
| Testes de navegador sobre o build (o comando constrói antes), com o backend simulado | `npm run e2e` |
| Testes de navegador contra a aplicação real (ambiente do Compose no ar; senha da pessoa sintética em `NEXUS_SYNTHETIC_USER_PASSWORD`). O comando sobe o servidor de desenvolvimento, de onde os módulos do cliente HTTP são exercitados contra a aplicação. O pipeline os roda no job da imagem | `npm run e2e:runtime` |

O servidor de desenvolvimento encaminha `/app`, `/oauth2/authorization` e `/login/oauth2/code`
para o backend, então o navegador enxerga uma origem só e os cookies de sessão e de CSRF se
comportam como em produção. Uma diferença: um login iniciado nele volta para o endereço do backend
(`localhost:8080`), o único endereço de retorno registrado no provedor de identidade. Para rodar a aplicação no host (`bootRun`, perfil `dev`), o build da
interface precisa existir em `frontend/dist`: sem ele a aplicação recusa subir e diz qual página
faltou.

### Como acrescentar uma página

1. Criar `frontend/<nome>.html` e o módulo em `src/features/<capacidade>/`. O endereço é o nome
   do arquivo, sem subpasta. Página interna copia o cabeçalho e o esqueleto de uma existente e
   começa por `openAppPage`; se mostra uma organização, lê `organizationInAddress()` e o passa a
   `openAppPage` e a `createOrganizationScope`.
2. Incluir a página em `PAGES` (`vite.config.js`) e o endereço em `shared/utils/app-routes.js`.
3. Incluir o endereço e o arquivo em `StaticPage`, e o arquivo correspondente em
   `backend/src/test/resources/web-fixture/`. A cadeia de segurança e o mapeamento seguem o
   catálogo.
4. Incluir o endereço no seletor `uri!~"..."` das regras `NexusServerErrors` e
   `NexusReadLatencyHigh` e dos dois painéis correspondentes. `ObservabilityConfigurationFilesTest`
   falha enquanto isso não for feito (seção 8).
5. Escrever os testes de navegador da página em `tests/e2e/pages/` e acrescentá-la aos de largura
   (`responsive.spec.js`), aos de teclado (`keyboard.spec.js`) e, nos cenários contra a aplicação
   real, às páginas que devolvem o visitante sem sessão à entrada e aos arquivos que o catálogo
   recusa (`runtime/sign-in.spec.js`).
6. Incluir o endereço na lista `pages` de `scripts/smoke-test.sh`, que confere na imagem empacotada
   que a página é servida, com a política de conteúdo e com todos os arquivos que carrega.
7. Rever os textos da landing que dizem o que já funciona (seção 3.1).

O `Dockerfile` copia os arquivos `*.html` por padrão e não precisa mudar.

Uma **página de erro** segue outro caminho: entra em `PAGES` e em `ErrorPage`, com o documento de
exemplo em `web-fixture/`, e a regra que a escolhe em `ProblemRepresentation`. Não entra em `StaticPage`,
em `app-routes.js` nem na lista `pages` do smoke, porque não tem endereço. Não pode ter script, nem
depender de um arquivo para ser entendida (seção 3.10).

## 7. Testes

| Camada | O que prova | Onde | Quantidade |
|---|---|---|---|
| Módulos (Vitest, jsdom) | Cliente HTTP (CSRF, limite de tempo, cancelamento, versões, idempotência, sessão perdida), Problem Details, mensagens de erro, escopo de organização, paginação por cursor, sessão, construção de DOM sem interpretar marcação, componentes (formulário, estado de erro, paginação, sessão encerrada, diálogo de confirmação, avisos), recarga de página restaurada pelo histórico, contraste dos tokens, regras de lint; destino de quem entra, endereços das páginas e organização lida do endereço, identificadores, papéis, identificador derivado do nome, token do convite, cabeçalho com o seletor, API de organizações e o limite do FREE igual na landing e no formulário; datas, o que cada papel pode pedir na tela de membros, as regras da troca de papel, API de membros e convites, diálogo de formulário que não fecha com o pedido em curso, lista paginada e a apresentação de pessoas e convites; endereço e caminho de um projeto, API de projetos, o que o cartão de uso diz a cada papel, o diretório de nomes, a mescla de versões depois de um `412`, a página que perde a organização ou o projeto, Tab retido enquanto um modal abre e o retorno do foco; ciclo de vida e atraso de uma tarefa, a mudança de situação sobre um cartão desatualizado, os filtros lidos do endereço, quem pode receber uma tarefa, dias do calendário em três fusos e o diálogo que não aceita entrada enquanto fecha; os números do dashboard conforme o papel, o primeiro acesso, as frases dos eventos de auditoria comparadas com o catálogo do contrato, as larguras da barra de andamento e a distinção das cores dela; o plano em vigor e o seu período, o que os números dizem em cada situação do limite, as duas respostas que discordam, a comparação dos planos, quem lê o quê sobre a contratação, e preço, período e limites iguais na landing e nas telas; os filtros da auditoria lidos do endereço, os dias do período convertidos em instantes em três fusos e na mudança de horário, as ações e os recursos comparados com o contrato, o item de cada evento, e o nome e a leitura da organização; o CPF e o CNPJ de quem paga, inclusive o alfanumérico, a conferência do cartão pela hora do servidor, a biblioteca que o cifra (a que não chega, a que chega depois de a pessoa desistir e a que recusa), os dados que o banco pede no débito e cada fim da confirmação dele, o envio sem resposta, a cobrança acompanhada até o desfecho, com as perguntas que param e as que continuam, o QR Code lido de volta por outro leitor, e o que o histórico diz de cada movimento de dinheiro | `frontend/tests/unit/` | 2.321 em 88 arquivos |
| Navegador, backend simulado (Playwright, Chromium) | O que cada tela faz com cada resposta, sobre o build (`vite preview` servindo o `dist/` que vai para a imagem) e sob a política de conteúdo de produção: estados, teclado, foco, acessibilidade (axe), console sem erro, larguras de 320 a 1920 px sem rolagem horizontal. A referência do Design System não entra no build e é aberta no servidor de desenvolvimento, onde os quatro componentes que trabalham com a API são operados de verdade | `frontend/tests/e2e/pages/` | 1.679 aprovados nos projetos desktop e mobile; 313 pulados num dos dois, de propósito (teclado, arrastar com o mouse, iteração de larguras e os dois testes do próprio verificador de acessibilidade rodam no desktop) |
| Navegador, aplicação real (Playwright) | A entrega: páginas e arquivos da imagem sob a política que a aplicação envia, login no Keycloak, sessão, cookie `HttpOnly`, nada em web storage, saída nas duas pontas. O contrato de que o cliente depende: token CSRF aceito, `ETag` devolvido, `412` para versão antiga e `428` sem versão, lista real percorrida por cursor, cursor recusado, `404` para organização alheia, sessão perdida anunciada uma vez e retomada por login em outra aba. A jornada de onboarding: organização criada pelo formulário, troca pelo seletor com duas abas em organizações diferentes, convite recusado para a conta errada e ainda válido, aceite pela pessoa convidada depois de entrar em outra aba, sessão perdida fechando as páginas; e as páginas internas devolvendo o visitante sem sessão à entrada. A jornada de membros e convites, numa organização criada para ela: convite emitido na tela com o link lido uma única vez; o único proprietário sem poder se rebaixar nem sair; aceite pela pessoa convidada, que passa a ler os membros com o papel recebido; troca de papel refletida na página de quem mudou; remoção com perda imediata do acesso; convite revogado na tela, cujo link passa a ser recusado. A jornada de projetos: criação pela tela, uso do plano até o limite do FREE e a recusa do sexto projeto, participantes adicionados e removidos, o mesmo projeto editado em duas abas (a segunda recebe `412`, mantém o que digitou e só salva num segundo envio), arquivamento que devolve a vaga, e quem não participa sem ver o projeto. A jornada de tarefas: criação para uma pessoa que a inicia e conclui na própria sessão, a mesma tarefa editada em duas abas, o cartão desatualizado que não vira reabertura, o cartão arrastado, as tarefas abertas que saem de quem passa a leitor e o projeto arquivado só para consulta. A jornada do dashboard: os números conferidos com o trabalho que a própria jornada criou, os de quem é Membro só dos projetos dele, e o atalho que cria um projeto. A jornada do plano: a tela mostra o limite que a aplicação devolve, o consumo acompanha os projetos criados e arquivados, e quem é Membro lê os números da organização inteira. A jornada da administração: o nome alterado em duas abas (a segunda recebe `412` e só salva num segundo envio), as duas alterações na trilha sem o nome nelas, os filtros, o período e as páginas que a aplicação responde, e o que cada papel encontra nas duas páginas. As recusas a quem navega: um endereço que não existe e um retorno de login que nenhum pedido espera respondem com a página e o status da recusa, e dela a pessoa chega à entrada ou a um login novo; nenhuma das duas encerra a sessão de quem já tinha entrado. A contratação do PRO, da página do plano ao período pago, com o provedor simulado (`payments.spec.js`): o Pix pedido pela tela ao preço do servidor, e a repetição que é a mesma cobrança; outro navegador que encontra a cobrança aberta e mostra o PRO de 30 dias quando a aplicação a descobre paga, com a segunda contratação recusada; e quem é Administrador sem contratar, sem ler a cobrança, e achando na trilha só a mudança de plano. A criação de organizações e a contratação respeitam os limites de produção: com eles esgotados, os cenários que dependem deles se declaram pulados, com o motivo | `frontend/tests/e2e/runtime/` | 56 |
| Entrega pelo backend (integração, PostgreSQL real) | Catálogo fechado, cabeçalhos, cache, `304`, compressão, métodos recusados, travessia de diretório, destino do login, sessão não renovada por página | `StaticPageDeliveryIntegrationTest` | 145 |
| Backend, unidade | Configuração obrigatória, entity tag, integridade do build na subida, documentos de erro e o código de suporte escapado, espelho da política, a imposta e a que só relata | `bootstrap/web/*Test` | 44 |
| Smoke do ambiente | Páginas, política, cache e todos os arquivos referenciados, na imagem empacotada; e duas recusas a quem navega, com a página certa | `scripts/smoke-test.sh`, seção "Interface" | 32 verificações (as treze páginas do catálogo e duas de erro) |

Resposta simulada prova a tela, não a integração; o projeto `runtime` prova a integração dos
fluxos que cobre. Nenhum substitui o outro. No pipeline, o projeto `runtime` roda no job da imagem,
contra o ambiente do Compose que ele acabou de subir (`.github/workflows/ci.yml`).

## 8. Pipeline, imagem e observabilidade

- **CI.** Job `Frontend lint, tests and build`, em containers fixados por digest: `npm ci`, lint,
  testes de módulos, build e `npm audit --audit-level=high` na imagem do Node.js; testes de
  navegador na imagem do Playwright, com o binário do Node.js 22 da primeira (o passo falha se a
  versão em uso não for a fixada). As páginas do produto são abertas a partir do `dist/`, e esse
  `dist/` é o que entra na imagem da aplicação: o job de imagem depende deste e do de backend.
- **Imagem.** O estágio `web` do `Dockerfile` faz o mesmo build para quem constrói localmente
  (`docker compose up --build`); no pipeline ele é substituído pelo `dist/` do job
  (`--build-context web=`), como já acontece com o jar.
- **Dependências.** Versões exatas em `package.json`, registradas em `versions.lock`;
  `npm ci` confere o hash de integridade de cada pacote; o Trivy do pipeline lê
  `frontend/package-lock.json`.
- **Análise estática.** O workflow `CodeQL` ganhou o job `Analyze (javascript-typescript)`, que
  lê o código-fonte da interface sem instalar dependências, com as consultas `security-extended`.
- **Gate pré-push.** O hook versionado não roda os checks do frontend (exigiria Node.js em toda
  máquina que faz push). Eles rodam no pipeline; para que bloqueiem a integração, os dois checks
  novos (`Frontend lint, tests and build` e `Analyze (javascript-typescript)`) precisam ser
  acrescentados às regras da `main` pelo responsável
  ([estratégia de CI/CD](../operations/CI_CD_STRATEGY.md), seção 6.3.1; `EXT-08`).
- **Alertas.** Páginas e arquivos são servidos sem tocar o banco: continuam respondendo `200` em
  milissegundos enquanto a API falha. Contados no total, diluiriam a taxa de erro e a latência de
  leitura até um incidente deixar de alertar. As regras `NexusServerErrors` e
  `NexusReadLatencyHigh`, e os painéis que mostram os mesmos números, deixam esses endereços fora
  do total; um `5xx` em qualquer endereço continua contando como erro.

## 9. Limitações conhecidas

- **A biblioteca oficial do PagBank não é exercitada pelos testes.** Eles servem, no endereço oficial,
  uma substituta que cifra de verdade com a chave recebida. Que a biblioteca real carregue e funcione sob
  a política da página só o sandbox prova (`EXT-03`): se ela pedir um segundo arquivo, o navegador o
  bloqueia, e a tela diz que o cartão está indisponível.
- Com o PagBank, o cartão de débito não aparece na contratação enquanto estiver desligado (`PAY-09`,
  `GOV-22`). O provedor simulado o oferece, sem autenticação e sem pedir dados de cartão, o que não prova o
  débito. Os testes de navegador o exercitam com uma biblioteca substituta, que abre a própria janela: o que
  a biblioteca real abre, e se algo dela fica na tela quando o tempo acaba, só o sandbox mostra. O boleto
  não aparece em nenhum dos dois: depende da aprovação do prazo de vencimento (`PAY-12`).
- Quem abriu a contratação antes de uma mudança de preço lê o preço antigo no resumo. O cobrado é sempre o
  que o backend calcula, e é o que a tela de acompanhamento mostra.
- A auditoria não tem filtro por autor: a rota não recebe um, e filtrar só a página carregada esconderia
  eventos sem avisar. O histórico de um membro mostra o que foi feito com ele, e não o que ele fez. Fica
  como extensão a decidir, no backend primeiro.
- O histórico de um projeto mostra o começo primeiro. Quem quer o que mudou por último num projeto com
  mais de vinte e cinco registros precisa avançar as páginas: o contrato não tem ordem inversa nem salto
  para o fim.
- A auditoria não mostra o nome de um projeto, de uma tarefa nem de uma pessoa convidada, porque a trilha
  não os guarda. Os nomes dos membros são os de hoje, e quem saiu aparece pelo final do identificador.
- Um filtro da auditoria que mostra "Nenhum evento" vale para o momento da leitura: a lista não se
  atualiza sozinha, como as demais.
- No telefone, as seis seções de quem é proprietário ou administrador não cabem na largura: a linha rola
  de lado, com a seção aberta à vista.
- O dashboard mostra o momento da leitura. Não há histórico nem tendência, porque o backend não guarda
  os números de ontem, e a página não se atualiza sozinha: o que outra pessoa fez aparece ao recarregar.
- O dashboard não lista as tarefas atrasadas: diz quantas são. Encontrá-las exige abrir os projetos,
  pelo mesmo motivo do item seguinte.
- A landing diz que o pagamento usa um provedor de testes, no aviso do topo, nos planos e nas perguntas.
  Esses textos mudam com a autorização para cobrar de verdade; o texto todo volta a ser conferido contra
  o produto na revisão `WEB-11`.
- As tarefas não têm filtro de atrasadas nem de "sem responsável", nem busca ou ordenação por prazo:
  `GET /projects/{projectId}/tasks` só recebe situação, responsável e paginação, sempre das mais
  recentes às mais antigas. Filtrar só as páginas carregadas esconderia tarefas sem avisar. A marca
  "Atrasada" aparece em cada tarefa, e quem procura as atrasadas de um projeto grande precisa
  percorrer as páginas. Fica como extensão a decidir, no backend primeiro.
- Uma mudança de situação pedida num cartão custa duas requisições (a leitura da versão e a
  alteração), porque o item da lista não traz a tag.
- Uma criação de tarefa que termina sem resposta não pode ser repetida com segurança, pelo mesmo
  motivo da criação de projeto: a rota não aceita chave de idempotência.
- A escolha do responsável lê até mil participantes e mil membros. Acima disso, quem ficou de fora
  não aparece entre as opções.
- Arrastar um cartão foi feito e testado para o mouse. Teclado e toque usam os botões e o diálogo, que
  fazem tudo o que o arrastar faz.
- Quando a lista está além da primeira página, o aviso de "Tarefa criada" não diz que a tarefa nova
  está na primeira. É o comportamento das demais listas do produto.
- As tarefas não se atualizam sozinhas: o que outra pessoa fez aparece na próxima leitura (recarga,
  filtro ou alteração). O pedido feito sobre um cartão desatualizado é detectado (seção 3.5).
- A lista de projetos não tem filtro por situação nem busca por nome: o contrato não oferece
  (`GET /projects` só recebe `limit` e `cursor`), e filtrar só a página carregada esconderia
  projetos sem avisar. Ativos e arquivados aparecem juntos, com a situação escrita em cada item.
  Fica como extensão a decidir, no backend primeiro.
- A lista de participantes de um projeto não mostra o papel de cada pessoa na organização: a API
  responde identificador e data, e o nome vem da lista de pessoas da organização, que traz só
  identificador e nome. Quem é leitor vê os participantes pelo final do identificador, porque a
  API não responde essa lista ao papel dele.
- Os nomes dos participantes são lidos até mil pessoas da organização (dez páginas de cem) e os
  participantes que o diálogo de adição marca como "Já participa", até mil por projeto. Acima
  disso a tela continua correta e fica menos informativa: aparece o final do identificador, e
  ninguém é marcado.
- O PRO em vigor na página do plano é conferido na aplicação real, contratado pela página e pago no
  provedor de pagamento simulado do laboratório (`runtime/payments.spec.js`), numa organização sem nenhum
  projeto. Com projetos em uso, só é visto com resposta simulada.
- A página do plano mostra o momento da leitura. Não há histórico de planos nem aviso de que um período
  está perto do fim, e um período que termina com a página aberta só aparece ao recarregar.
- O estado "acima do limite" (um período PRO que termina com mais projetos ativos do que o FREE
  permite) não foi reproduzido contra a aplicação real, porque exigiria esperar os 30 dias do período.
  Está coberto com resposta simulada, nos testes de módulo do cartão e nos testes do backend.
- Uma criação de projeto ou de tarefa que termina sem resposta não pode ser repetida com segurança: as
  rotas não aceitam chave de idempotência. A tela procura o item na lista antes de a pessoa decidir, o
  que reduz o risco e não o elimina: nomes repetidos são aceitos, e o pedido pode terminar depois da
  leitura. Aceitar `Idempotency-Key` nas duas rotas fecharia o caso e muda o contrato: é uma extensão
  proposta, pendente de aprovação.
- O Nexus não envia e-mail: quem convida entrega o link, que a tela mostra uma única vez. Um link
  perdido não é recuperável (o backend guarda só o hash do token); a saída é revogar o convite e
  criar outro, e a tela diz isso.
- A lista de membros não tem busca por nome nem outro filtro além da situação: o contrato não
  oferece, e filtrar só a página carregada esconderia pessoas sem avisar. Fica como extensão a
  decidir, no backend primeiro.
- Quem foi removido aparece sem nome na vista "Removidos" (regra `GOV-27` do backend, explicada
  na tela), e a lista de convites só diz quem emitiu quando foi a própria pessoa ("por você"): o
  contrato identifica o emissor por identificador, sem nome.
- A tela não esconde os botões de alterar e remover da única pessoa proprietária: só o backend
  sabe quantos proprietários ativos existem em todas as páginas da lista. A tentativa é recusada
  (`409 organization.last_owner`) e explicada.
- O papel que decide o que a página oferece é o lido quando ela abriu. Se o papel da pessoa muda
  com a página aberta, os botões continuam como estavam até a recarga; o backend recusa o que o
  papel novo não permite, e a tela explica e atualiza as listas.
- A cópia automática do link usa a área de transferência do navegador, que só existe em contexto
  seguro (HTTPS ou `localhost`) e com permissão. Fora disso a tela seleciona o link e diz como
  copiar à mão.
- Um diálogo de formulário não pode ser deixado enquanto o pedido está em curso (seção 3.3). Com
  uma conexão que emudece, a espera vai até o limite de 30 segundos de todo pedido; depois dele o
  diálogo é liberado com o aviso de que a alteração não foi confirmada.
- Quando a página descobre, no meio do uso, que a organização foi suspensa ou deixou de ser da
  pessoa, o conteúdo, a navegação da organização e o título mudam na hora, mas o seletor do
  cabeçalho continua mostrando a organização até a próxima carga: a lista de organizações é lida
  uma vez, quando a página abre.
- Se duas pessoas removem o mesmo membro quase ao mesmo tempo, a segunda recebe
  `409 organization.membership_already_revoked`, lê "Esta pessoa já foi removida" e vê a lista
  atualizada. O mesmo vale para um convite revogado duas vezes (`409 invitation.not_pending`).
- A lista fora da região que anuncia o conteúdo (`aria-live="off"`) e a borda da vista escolhida
  do filtro foram conferidas pela árvore de acessibilidade e pelo contraste medido no Chromium.
  Não houve verificação com leitor de tela real nem em `forced-colors`; ficam para `WEB-11`.
- O convite vencido não foi reproduzido contra a aplicação real (exigiria esperar os 7 dias): a
  situação "Vencido" é coberta com resposta simulada e nos testes do backend.
- Quem abre um convite sem sessão entra em outra aba. Se essa pessoa ainda não participa de
  nenhuma organização, a aba do login termina no formulário de criação, que avisa que basta voltar
  à aba do convite. Um login na própria aba perderia o token, que não é guardado em lugar nenhum
  (seção 3.2).
- O nome mostrado no cabeçalho é o gravado naquele login: uma mudança de nome no provedor de
  identidade aparece no login seguinte.
- A suspensão de uma organização foi conferida na aplicação real por um laboratório manual
  (suspensão e reativação pelo procedimento do operador, com a lista, o seletor e a página
  observados no navegador). A regressão automatizada desse estado está no projeto com backend
  simulado e nos testes do backend; o projeto `runtime` não suspende organizações, porque isso
  exige um operador da plataforma cadastrado no banco.
- A recusa `auth.session_expired` não é reproduzida contra a aplicação real: exigiria esperar o
  limite de 30 minutos. Está coberta com resposta simulada e nos testes do backend.
- As telas mostradas na landing só mudam quando alguém roda `npm run images:landing`, e as da galeria
  com a massa de demonstração, `npm run images:demo`: nenhum teste compara a imagem com a interface
  atual, porque a renderização do texto varia entre máquinas.
- O preço, o período e o limite do PRO que a interface mostra estão escritos nela (decisão `GOV-38`):
  uma vez nos scripts, em `plans.js`, e na landing. Testes as mantêm iguais entre si e ao catálogo do
  banco (seção 3.7), mas quem mudar o catálogo ainda precisa mudar as duas cópias no mesmo PR.
- Abaixo de 992 px o cabeçalho da landing não mostra os links das seções; o rodapé os repete.
- O contraste que os testes medem é uma amostragem sobre os estilos computados (seção 3), e os
  testes de navegador rodam só no Chromium. Não foram verificados o modo de alto contraste do
  sistema (`forced-colors`) nem o marcador das perguntas no Safari; ficam para a revisão `WEB-11`.
- Um endereço que o servidor recusa antes de a aplicação recebê-lo (`%2F` no caminho, cabeçalhos acima de
  8 KB) responde JSON também a quem navega ([catálogo de erros](../api/ERROR_CATALOG.md), seção 7).
- Com a aplicação fora do ar por completo não há página do Nexus: quem responde é o navegador ou, numa
  implantação, o proxy à frente dela.
- O tema da tela de login é montado no Keycloak do ambiente local. Um provedor de identidade de outro
  ambiente precisa recebê-lo na implantação; sem ele, o realm não encontra o tema `nexus`.
- Abrir `/home` sem sessão registra no console do navegador o `401` da consulta de sessão antes do
  redirecionamento; é o comportamento esperado do navegador para uma resposta `401`.
- Das peças de `shared/api`, as telas já usam o cliente, a sessão, as organizações, o escopo e a
  idempotência; dos quatro componentes de dados, o formulário, o estado de erro e o aviso de
  sessão. A paginação por cursor e o controle de paginação passaram a ter tela de produto com a
  de membros (`WEB-06`), e as versões (`ETag` e `If-Match`) com a página do projeto (`WEB-07`,
  seções 3.4 e 3.5).
- Depois do login em outra aba a pessoa volta à mesma página, mas um login feito na própria aba
  (pelo botão "Ir para a página de entrada") termina em `/home`, que a encaminha para a lista ou
  para a sua organização, e não no endereço em que ela estava: o destino depois do login é fixo
  por segurança. Voltar ao endereço de origem exigiria uma lista fechada de destinos no backend;
  não foi feito nesta entrega, porque nenhuma jornada entregue depende disso (o convite usa a
  outra aba).
- A busca do convite, do projeto e da tarefa depois de uma resposta perdida lê só os 100 itens mais
  recentes, e a do papel de um membro, no máximo dez páginas de 100. Quando o que se procura não está
  ali, a tela diz que não sabe.
- O aviso de sessão só enxerga diálogo e painel feitos com `Modal` e `Offcanvas` do Bootstrap,
  porque os acompanha pelos eventos deles. Uma sobreposição feita de outro modo receberia o
  diálogo de sessão por cima; a diretriz de frontend proíbe esse outro modo.
- As mensagens existem só em português do Brasil, e os textos compartilhados são genéricos por
  natureza: cada tela precisa nomear as causas que conhece (limite do plano, projeto arquivado).
- Os cenários do cliente contra a aplicação real que exercitam o contrato de versões e a
  paginação de uma lista longa (`runtime/api-client.spec.js`) rodam os módulos a partir do
  servidor de desenvolvimento, e não do pacote. Os cenários de onboarding, os de membros e
  convites e os de projetos rodam sobre as páginas da imagem; nos de projetos, o `412` real é
  tratado pela página empacotada.
- Uma página com dados da sessão se recarrega quando o navegador a restaura do histórico (cache de
  voltar e avançar), para não mostrar os dados de uma sessão encerrada. A regra tem teste de
  módulo, mas não foi observada em navegador: no Chromium dos testes a página não é restaurada
  desse cache e a navegação comum já a carrega de novo. Falta conferir em Firefox e Safari
  (`WEB-12`).
- Tema escuro, internacionalização e modo offline não existem.
- Só o Chromium é exercitado nos testes de navegador.
