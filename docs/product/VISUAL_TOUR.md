# O Nexus em telas

Todas as telas do produto, na ordem em que uma equipe as encontra. São capturas do sistema em
execução; clique em qualquer uma para abri-la no tamanho natural.

**Ambiente de demonstração com dados sintéticos.** Empresas, pessoas, projetos e pagamentos são
fictícios. Para navegar por eles na sua máquina, suba o ambiente e rode
[`scripts/demo-data.sh`](../../scripts/demo-data.sh) ([como fazer](../../README.md#executar-localmente)).

> **English summary:** Every screen of Nexus, captured from the running system with synthetic data and
> organized by user journey: arrival and sign-in, organizations, dashboard, projects, tasks, team, plan
> and purchase, audit trail, phone layouts, failures, operations dashboards and the design system reference.

A origem de cada imagem (commit, como foi produzida, data) está na
[política de capturas](../assets/screenshots/README.md). As telas do produto que aparecem dentro da
landing page são da própria interface, com dados de exemplo.

## Chegar e entrar

A landing page apresenta o produto e leva ao login, feito no Keycloak.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-entry-page.light.png"><img src="../assets/screenshots/web-entry-page.light.png" alt="Primeira tela da landing page do Nexus em 1440 px, servida pela aplicação: cabeçalho com a marca, os links Recursos, Colaboração, Segurança, Planos e Perguntas e o botão Entrar; logo abaixo, a faixa 'Ambiente de demonstração', que diz que nenhum dinheiro real é cobrado nesta versão, que a contratação do PRO usa um provedor de pagamento de testes e que os dados devem ser fictícios; título 'Projetos e tarefas da sua empresa em um só lugar', botões Entrar e Conhecer os recursos e a nota de que toda organização começa no plano FREE, com até 5 projetos ativos. Abaixo, o dashboard de uma organização de exemplo no computador e a lista de projetos dela no telefone."></a>
      <br><sub>Landing page (1440 px), no ambiente do Compose: o que o visitante vê ao abrir. A faixa no topo avisa que o pagamento é de testes; as telas são da própria interface, com dados de exemplo. <a href="../assets/screenshots/web-landing-page-full.light.png">Página inteira</a>.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-sign-in.light.png"><img src="../assets/screenshots/web-sign-in.light.png" alt="Tela de login em português, com a marca do Nexus, os campos de e-mail ou usuário e de senha, vazios, e o botão Entrar."></a>
      <br><sub>Login pelo Keycloak, com a identidade do produto. A senha é digitada no provedor e nunca passa pela aplicação. <a href="../assets/screenshots/web-sign-in-mobile.light.png">Em 390 px</a>.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-landing-collaboration.light.png"><img src="../assets/screenshots/web-landing-collaboration.light.png" alt="Seção Colaboração da landing page em 1440 px: três passos numerados (criação da organização; convite por link, que aparece uma única vez e vale por 7 dias; aceite pela pessoa convidada), a tela de membros de uma organização de exemplo, com a legenda 'Tela do Nexus com dados de exemplo.', e a lista do que cada papel pode fazer: Proprietário, Administrador, Gestor, Membro e Leitor."></a>
      <br><sub>Landing page, seção Colaboração: convite por link e os cinco papéis, como o backend os aplica. A tela de membros é a da própria interface, com dados de exemplo.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-landing-plans.light.png"><img src="../assets/screenshots/web-landing-plans.light.png" alt="Seção Planos da landing page em 1440 px: dois cartões lado a lado. FREE, sem custo, até 5 projetos ativos, sem prazo de validade. PRO, R$ 49,90 por 30 dias em pagamento único, até 50 projetos ativos, sem renovação automática, com o selo 'Contratação em ambiente de testes'. Abaixo dos cartões, a nota de que o valor do PRO é o definido para a homologação do produto e de que nenhum dinheiro real é cobrado nesta versão."></a>
      <br><sub>Landing page, seção Planos: o PRO aparece com o limite e o preço aprovados para a homologação, e com o aviso de que a contratação é em ambiente de testes.</sub>
    </td>
  </tr>
</table>

## Criar e escolher a organização

Quem ainda não participa de nenhuma organização cria a sua. Quem participa de várias escolhe onde trabalhar.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-organization-creation.light.png"><img src="../assets/screenshots/web-organization-creation.light.png" alt="Formulário de primeiro acesso em 1440 px, depois do login pelo Keycloak: cabeçalho com a marca, o seletor 'Organizações' e o menu da conta com o nome da pessoa sintética; título 'Crie sua organização' com as boas-vindas; campo 'Nome da organização' preenchido com Agência Lume Digital; campo 'Identificador' com agencia-lume-digital, derivado do nome, e a ajuda de que ele é único na plataforma e não pode ser alterado depois; botão 'Criar organização'; quadro 'O que acontece ao criar': a pessoa passa a ser a proprietária, a organização começa no plano FREE com até 5 projetos ativos, e a criação fica na trilha de auditoria; por fim, a orientação de que quem recebeu um convite não precisa criar outra organização e deve voltar à aba do convite."></a>
      <br><sub>Primeiro acesso, depois do login pelo Keycloak com a pessoa sintética: quem não participa de nenhuma organização chega direto ao formulário de criação.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-organizations.light.png"><img src="../assets/screenshots/web-organizations.light.png" alt="Lista 'Suas organizações' com duas organizações, o papel da pessoa em cada uma e o botão para criar outra."></a>
      <br><sub>Uma pessoa, várias organizações, um papel em cada uma.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-organization-switcher.light.png"><img src="../assets/screenshots/web-organization-switcher.light.png" alt="Página de uma organização em 1440 px com o seletor do cabeçalho aberto: sob 'Suas organizações', Agência Lume Digital com o papel Proprietário e a marca de atual, e Vértice Serviços Empresariais com o papel Gestor; abaixo, 'Ver todas as organizações' e 'Nova organização'. Atrás do menu, o dashboard da organização: os números, o andamento das tarefas, o começo das atividades recentes, o uso do plano e o papel da pessoa."></a>
      <br><sub>Seletor de organização. Trocar é seguir um link: a organização da tela vem sempre do endereço, e duas abas trabalham em organizações diferentes sem interferência.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-organization-suspended.light.png"><img src="../assets/screenshots/web-organization-suspended.light.png" alt="Página de uma organização suspensa em 1440 px: o seletor do cabeçalho mostra Vértice Serviços Empresariais. No lugar dos dados, um cartão com o sinal de pausa nas cores de atenção, o título 'Vértice Serviços Empresariais está suspensa', a explicação de que os dados estão preservados mas nada pode ser consultado ou alterado até a reativação, a de que só a equipe que opera o Nexus suspende e reativa uma organização, e o botão 'Ver suas organizações'."></a>
      <br><sub>Organização suspensa por um operador da plataforma: continua visível no seletor e na lista, com explicação e sem acesso aos dados.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/web-organization-settings.light.png"><img src="../assets/screenshots/web-organization-settings.light.png" alt="Página 'Configurações' da Agência Lume Digital em 1440 px, vista pela proprietária: na navegação da organização, 'Configurações' marcada. No cartão 'Dados da organização', o botão 'Alterar nome' e os dados: nome, identificador agencia-lume-digital, situação Ativa, papel Proprietário e o código para integrações. Ao lado, a nota 'O que pode mudar': só quem é proprietário altera o nome, e a mudança fica registrada na auditoria; o identificador não muda; e só a equipe que opera o Nexus suspende ou reativa uma organização."></a>
      <br><sub>Configurações: os dados da organização. Só quem é Proprietário altera o nome.</sub>
    </td>
  </tr>
</table>

## Acompanhar o trabalho

O que cada pessoa vê depende do papel e dos projetos de que participa.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-dashboard.webp"><img src="../assets/screenshots/demo-dashboard.webp" alt="Visão geral da Aurora Digital em 1440 px, vista pela proprietária Helena Prado. Ao alto, o nome da organização com os botões 'Convidar pessoa' e 'Novo projeto'. Abaixo, quatro números: 7 projetos ativos, 13 tarefas pendentes, 2 atrasadas, com um sinal de atenção, e 6 membros. Uma barra mostra o andamento: 7 de 20 tarefas concluídas, 2 bloqueadas, 5 em andamento e 6 a fazer. Ao lado, o plano PRO com 7 de 50 projetos ativos e o papel da pessoa."></a>
      <br><sub>Visão geral, como a proprietária vê: números do backend, andamento das tarefas e uso do plano.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-dashboard-member.webp"><img src="../assets/screenshots/demo-dashboard-member.webp" alt="A mesma organização vista por Rafael Lima, que é Membro: 3 projetos de que participa, 8 tarefas pendentes, 1 atrasada e 6 membros; 4 de 12 tarefas concluídas. A navegação não mostra Membros, Auditoria nem Configurações."></a>
      <br><sub>A mesma página para quem é Membro: só os projetos de que participa.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-dashboard.light.png"><img src="../assets/screenshots/web-dashboard.light.png" alt="Dashboard da Agência Lume Digital em 1440 px, visto pela proprietária: navegação da organização com 'Visão geral', marcada, 'Projetos', 'Membros', 'Plano', 'Auditoria' e 'Configurações', o nome da organização e os botões 'Convidar pessoa' e 'Novo projeto'. Quatro números em um cartão: 5 projetos ativos, mais 1 arquivado; 7 tarefas pendentes, a fazer, em andamento ou bloqueadas; 1 tarefa atrasada, com um sinal de atenção; 3 membros ativos. Em 'Andamento das tarefas', '2 de 9 tarefas concluídas', uma barra dividida em quatro partes e a lista com os números: 2 concluídas, 1 bloqueada, 2 em andamento e 4 a fazer; a nota diz que 1 tarefa cancelada fica fora da conta. Em 'Atividades recentes', os oito últimos eventos, como 'Você concluiu uma tarefa' e 'Carla Synthetic editou uma tarefa', com data e hora, e o link 'Ver o histórico completo'. Ao lado, o uso do plano FREE, 5 de 5 projetos ativos, com o que libera uma vaga e o link 'Ver plano e consumo'; o papel Proprietário; e os dados da organização, com a situação Ativa."></a>
      <br><sub>Dashboard da organização, como a proprietária vê: todo número vem do backend. <a href="../assets/screenshots/web-organization-overview-mobile.light.png">Em 390 px</a>.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-dashboard-member-view.light.png"><img src="../assets/screenshots/web-dashboard-member-view.light.png" alt="O mesmo dashboard visto por Bruno Synthetic, que é Membro, em 1440 px: o texto sob o nome diz 'O andamento dos projetos de que você participa nesta organização.', a navegação tem 'Visão geral', 'Projetos' e 'Plano', sem 'Membros', e o único botão é 'Ver seus projetos'. Os números cobrem só os projetos dele: 2 projetos ativos, com a nota 'De que você participa', 5 tarefas pendentes, nenhuma atrasada, e 3 membros ativos na organização. O andamento mostra 1 de 6 tarefas concluídas. Não há cartão de atividades recentes. O uso do plano, 5 de 5 projetos ativos, é o da organização inteira."></a>
      <br><sub>O mesmo dashboard para quem é Membro: os números cobrem só os projetos de que participa, e a tela diz isso.</sub>
    </td>
  </tr>
</table>

## Conduzir projetos

Criar, editar, escolher participantes, arquivar e consultar o histórico.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-projects.webp"><img src="../assets/screenshots/demo-projects.webp" alt="Projetos da Aurora Digital em 1440 px: cartões com nome, descrição, situação Ativo e data de criação, entre eles Painel de indicadores, Central de atendimento, Site institucional, Campanha de lançamento, Migração do faturamento e Aplicativo de campo. Ao lado, o uso do plano PRO: 7 de 50 projetos ativos."></a>
      <br><sub>Projetos da organização e o uso do plano.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-projects-free-limit.webp"><img src="../assets/screenshots/demo-projects-free-limit.webp" alt="Projetos da Horizonte Tecnologia, no plano FREE, com 5 de 5 projetos ativos: o medidor está cheio e um aviso diz que o limite foi atingido, que arquivar um projeto libera uma vaga e que o PRO permite até 50."></a>
      <br><sub>O limite do FREE: o que aconteceu e as duas saídas.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-projects-and-plan-usage.light.png"><img src="../assets/screenshots/web-projects-and-plan-usage.light.png" alt="Página 'Projetos' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', esta marcada, 'Membros', 'Plano', 'Auditoria' e 'Configurações'; o texto 'Todos os projetos desta organização, dos mais recentes aos mais antigos.' e o botão 'Novo projeto'. Sob 'Projetos da organização', quatro cartões, um por projeto, com nome, descrição, data de criação e situação: Portal do cliente, Campanha de lançamento e Integração com o ERP, ativos, e Site institucional 2026, arquivado. Ao lado, o cartão 'Uso do plano', com o selo 'Plano FREE', a frase '3 de 5 projetos ativos', um medidor preenchido até três quintos e a nota de que restam 2 vagas e de que projetos arquivados não contam no limite, e o link 'Ver plano e consumo'."></a>
      <br><sub>Projetos de uma organização e o uso do plano. O medidor informa; quem decide se cabe mais um projeto é a API. <a href="../assets/screenshots/web-projects-mobile.light.png">Em 390 px, no limite do plano</a>.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-project-creation-plan-limit.light.png"><img src="../assets/screenshots/web-project-creation-plan-limit.light.png" alt="Diálogo 'Novo projeto' sobre a página de projetos, em 1440 px, depois de uma criação recusada: o aviso 'O plano não tem vaga para outro projeto ativo' diz que nada foi criado, que arquivar um projeto que não esteja mais em uso libera uma vaga, e que o plano PRO permite até 50 projetos ativos, e manda ver em Plano e consumo o que está em vigor e como contratar. O campo 'Nome' continua com 'Central de relatórios'. Atrás do diálogo, a lista de projetos e o cartão de uso do plano com o medidor cheio, em cor de atenção."></a>
      <br><sub>O sexto projeto no plano FREE: a API recusa, e a tela diz o que libera uma vaga. Sobre o PRO, só o proprietário lê.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-project-creation.light.png"><img src="../assets/screenshots/web-project-creation.light.png" alt="Diálogo 'Novo projeto' sobre a página de projetos, em 1440 px: campo 'Nome' preenchido com Portal do cliente e com o anel de foco, campo 'Descrição (opcional)' preenchido, a ajuda de cada campo com o limite de caracteres e os botões 'Criar projeto' e 'Cancelar'. No canto, três avisos 'Projeto criado', um de cada projeto criado logo antes."></a>
      <br><sub>Criação de projeto.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-project-details.light.png"><img src="../assets/screenshots/web-project-details.light.png" alt="Página do projeto Portal do cliente em 1440 px, vista pela proprietária: o caminho de volta para os projetos da organização, o nome, a situação 'Ativo', a data de criação e os botões 'Editar' e 'Arquivar'; o cartão 'Descrição'; a seção 'Tarefas', com o botão 'Nova tarefa', o filtro por responsável, a escolha entre quadro e lista e as cinco colunas do quadro, ainda sem nenhuma tarefa; e o cartão 'Participantes', com o botão 'Adicionar participantes' e três pessoas, cada uma com a data desde que participa."></a>
      <br><sub>Página de um projeto. <a href="../assets/screenshots/web-project-archived-mobile.light.png">Um projeto arquivado, em 390 px</a>: só consulta, sem nenhum botão de alteração.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-project-participants-addition.light.png"><img src="../assets/screenshots/web-project-participants-addition.light.png" alt="Diálogo 'Adicionar participantes a Portal do cliente' sobre a página do projeto, em 1440 px: a explicação de que quem participa passa a ver o projeto e, se não tiver o papel de leitor, pode receber tarefas dele; a confirmação 'Bruno Synthetic agora participa de Portal do cliente.'; a lista de pessoas ativas da organização, com o botão 'Adicionar' para Carla Synthetic e o selo 'Já participa' para Bruno Synthetic e para Ana Synthetic, com a marca 'Você'; e o botão 'Concluir'."></a>
      <br><sub>Participantes: o diálogo continua aberto para adicionar várias pessoas, e cada adição é confirmada nele.</sub>
    </td>
    <td valign="top" colspan="2">
      <a href="../assets/screenshots/web-project-history.light.png"><img src="../assets/screenshots/web-project-history.light.png" alt="Fim da página do projeto em 1440 px, vista pela proprietária: o cartão 'Participantes' com três pessoas e, abaixo dele, o cartão 'Histórico', com a explicação de que vai do mais antigo ao mais recente e de que as mudanças nas tarefas não aparecem ali. Quatro registros, cada um com ícone, data e hora: 'Você criou o projeto', 'Você adicionou Bruno Synthetic ao projeto', 'Você adicionou Carla Synthetic ao projeto' e 'Carla Synthetic editou o nome ou a descrição'."></a>
      <br><sub>Histórico do projeto: quando foi criado, quem mudou o quê, quem entrou e quem saiu. Só proprietário, administrador e gestor o veem. <a href="../assets/screenshots/web-project-history-mobile.light.png">O mesmo histórico, em 390 px</a>.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-project-version-conflict.light.png"><img src="../assets/screenshots/web-project-version-conflict.light.png" alt="Diálogo 'Editar projeto' sobre a página do projeto, em 1440 px, depois de um salvamento recusado porque outra pessoa alterou o projeto. No topo, o aviso 'O projeto mudou enquanto você editava', que diz que as alterações ainda não foram salvas. Abaixo, um quadro diz que outra pessoa alterou o mesmo campo, mostra o nome atual, 'Portal de autoatendimento', avisa que salvar de novo substitui a versão atual e oferece o botão 'Usar a versão atual'. O campo 'Nome' continua com o que a pessoa tinha digitado, 'Portal do cliente e de parceiros'. No fim, os botões 'Salvar alterações' e 'Cancelar'."></a>
      <br><sub>Duas pessoas editaram o mesmo projeto. O que foi digitado fica, a versão atual aparece no mesmo diálogo, e só um segundo envio, feito pela pessoa, a substitui.</sub>
    </td>
  </tr>
</table>

## Organizar tarefas

O quadro e a lista têm os mesmos botões, e só aparecem as mudanças que o ciclo de vida permite.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-board.webp"><img src="../assets/screenshots/demo-board.webp" alt="Quadro de tarefas do projeto Portal do cliente em 1440 px, com cinco colunas: A fazer, Em andamento, Bloqueadas, Concluídas e Canceladas. Cada cartão traz título, prazo, responsável e o botão do próximo passo, como Iniciar, Concluir, Retomar ou Reabrir; uma tarefa em andamento está marcada como Atrasada. Abaixo começa a lista de participantes."></a>
      <br><sub>Quadro de tarefas: prazo, responsável e o próximo passo no próprio cartão.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-tasks-board.light.png"><img src="../assets/screenshots/web-tasks-board.light.png" alt="Seção 'Tarefas' da página de um projeto em 1440 px, vista pela proprietária, no quadro: o botão 'Nova tarefa', o filtro 'Responsável' em 'Todos os responsáveis' e a escolha entre 'Quadro', marcado, e 'Lista'. Cinco colunas, cada uma com o número de tarefas: A fazer, 2; Em andamento, 2; Bloqueadas, 1; Concluídas, 1; Canceladas, 1. Cada cartão traz o título, o prazo, quando há, o responsável ou 'Sem responsável' e um botão com o passo mais comum: Iniciar, Concluir, Retomar ou Reabrir; a tarefa cancelada não tem botão. 'Aprovar o orçamento de mídia', em andamento e com prazo em 1 de janeiro de 2027, tem a marca 'Atrasada'. Abaixo começa o cartão 'Participantes'."></a>
      <br><sub>Tarefas de um projeto em quadro. O cartão oferece o passo mais comum; as outras mudanças ficam no diálogo da tarefa, e arrastar é um extra para o mouse.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-tasks-list.light.png"><img src="../assets/screenshots/web-tasks-list.light.png" alt="A mesma seção em 1440 px, na lista: os filtros 'Responsável' e 'Situação' e a escolha entre 'Quadro' e 'Lista', esta marcada. As mesmas sete tarefas, uma por linha, com o título, o prazo, quando há, o responsável ou 'Sem responsável', a situação em um selo e o mesmo botão que o cartão do quadro oferece; a cancelada não tem botão. 'Aprovar o orçamento de mídia' tem a marca 'Atrasada' ao lado do prazo."></a>
      <br><sub>As mesmas tarefas em lista, com os mesmos botões. A vista e os filtros ficam no endereço: recarregar ou compartilhar o link mantém a escolha.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-task-creation.light.png"><img src="../assets/screenshots/web-task-creation.light.png" alt="Diálogo 'Nova tarefa' sobre a página do projeto, em 1440 px: campo 'Título' preenchido com Produzir as peças para redes sociais e com o anel de foco, campo 'Descrição (opcional)' preenchido, campo 'Responsável' com Bruno Synthetic e a ajuda de que podem receber tarefas os participantes do projeto, menos quem tem o papel de leitor, e campo 'Prazo (opcional)' com 09/01/2027 e a ajuda de que é o último dia para concluir e de que não há lembrete automático; botões 'Criar tarefa' e 'Cancelar'."></a>
      <br><sub>Criação de tarefa: responsável e prazo são opcionais.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-task-details.light.png"><img src="../assets/screenshots/web-task-details.light.png" alt="Diálogo de uma tarefa, 'Aprovar o orçamento de mídia', sobre o quadro, em 1440 px: situação 'Em andamento' com a marca 'Atrasada', responsável Carla Synthetic, prazo em 1 de janeiro de 2027, quando e por quem foi criada, quando foi atualizada e a frase 'Esta tarefa não tem descrição.'. Sob 'Mudar a situação', os botões 'Concluir', 'Bloquear', 'Voltar para A fazer' e 'Cancelar tarefa'; separado deles, o botão 'Editar tarefa'."></a>
      <br><sub>Uma tarefa: só aparecem as mudanças que o ciclo de vida permite a partir da situação atual.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-task-version-conflict.light.png"><img src="../assets/screenshots/web-task-version-conflict.light.png" alt="Diálogo 'Editar tarefa' sobre o quadro, em 1440 px, depois de um salvamento recusado porque outra pessoa alterou a tarefa. No topo, o aviso 'A tarefa mudou enquanto você editava', que diz que as alterações ainda não foram salvas. Abaixo, um quadro diz que outra pessoa alterou o mesmo e que o que foi escrito continua nos campos, mostra o prazo atual, 6 de janeiro de 2027, avisa que salvar de novo substitui a versão atual e oferece o botão 'Usar a versão atual'. Seguem os campos 'Título', 'Descrição' e 'Responsável'; o campo 'Prazo' começa no fim da área visível."></a>
      <br><sub>Duas pessoas mudaram o prazo da mesma tarefa: o mesmo tratamento do projeto, com a versão atual no próprio diálogo.</sub>
    </td>
  </tr>
</table>

## Montar a equipe

Convites por link, cinco papéis e a consequência de cada mudança dita antes de confirmar.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-members.webp"><img src="../assets/screenshots/demo-members.webp" alt="Membros da Aurora Digital em 1440 px: seis pessoas com nome, data de entrada, papel e os botões de alterar papel e remover. Abaixo começa a lista de convites."></a>
      <br><sub>A equipe: cinco papéis, convites e remoção.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-members-and-invitations.light.png"><img src="../assets/screenshots/web-members-and-invitations.light.png" alt="Página de membros da Agência Lume Digital em 1440 px, vista pela proprietária: cabeçalho com o seletor da organização e o menu da conta; navegação da organização com 'Visão geral', 'Projetos', 'Membros', esta marcada, 'Plano', 'Auditoria' e 'Configurações'; título 'Membros', o texto 'Quem participa desta organização, com qual papel, e quem foi convidado.' e o botão 'Convidar pessoa'. No cartão 'Pessoas da organização', o filtro com Ativos e Removidos e três pessoas, cada uma com a data em que entrou, o papel e os botões 'Alterar papel' e 'Remover': Bruno Synthetic, Administrador; Ana Synthetic, com a marca 'Você', Proprietário, e 'Sair da organização' no lugar de 'Remover'; e Carla Synthetic, Gestor. No cartão 'Convites', a nota de que o Nexus não envia e-mail, de que o link aparece uma única vez e vale por 7 dias, e quatro convites para endereços sintéticos, cada um com a data de criação e quem criou: um pendente para Membro, com a data e a hora em que vence e o botão 'Revogar'; um revogado para Leitor; e dois aceitos, para Gestor e para Administrador."></a>
      <br><sub>Membros e convites, como a proprietária vê. O que a página oferece segue o papel da pessoa; quem decide cada pedido é a API. <a href="../assets/screenshots/web-members-mobile.light.png">Em 390 px</a>.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-invitation-creation.light.png"><img src="../assets/screenshots/web-invitation-creation.light.png" alt="Diálogo 'Convidar pessoa' sobre a página de membros de Vértice Serviços Empresariais, em 1440 px: campo 'E-mail da pessoa' preenchido com um endereço sintético e a ajuda de que, para aceitar, a pessoa precisa entrar no Nexus com esse e-mail, já verificado; grupo 'Papel na organização' com os cinco papéis e a descrição de cada um, Gestor escolhido e com o anel de foco; a nota de que o Nexus não envia e-mail e de que no próximo passo o link do convite aparece uma única vez; botões 'Criar convite' e 'Cancelar'."></a>
      <br><sub>Criação de convite: e-mail e papel. O link aparece no passo seguinte, uma única vez; esse passo não é capturado, porque o link carrega o token do convite.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-member-role-change.light.png"><img src="../assets/screenshots/web-member-role-change.light.png" alt="Diálogo 'Alterar o papel de Carla Synthetic' sobre a página de membros, em 1440 px: grupo 'Novo papel' com os cinco papéis e a descrição de cada um, Leitor escolhido; quadro 'O que mais muda', que avisa que as tarefas abertas atribuídas a essa pessoa em projetos ativos ficam sem responsável e que voltar a outro papel depois não as devolve; botões 'Salvar papel' e 'Cancelar'."></a>
      <br><sub>Alteração de papel: o que mais muda é dito antes de salvar. Passar alguém a Leitor tira essa pessoa das tarefas abertas em projetos ativos.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-members-manager-view.light.png"><img src="../assets/screenshots/web-members-manager-view.light.png" alt="A página de membros da Agência Lume Digital vista por quem é Gestor, em 1440 px: o texto sob o título é 'Quem participa desta organização e com qual papel.' e não há botão 'Convidar pessoa'; o cartão 'Pessoas da organização' lista Bruno Synthetic, Administrador, Ana Synthetic, Proprietário, e Carla Synthetic, com a marca 'Você', Gestor, sem nenhum botão de alteração; o cartão 'Convites' diz que quem é proprietário ou administrador convida novas pessoas e altera papéis e que, com o papel dela, a pessoa consulta a lista de membros."></a>
      <br><sub>A mesma página para quem é Gestor: consulta a lista, sem botões de alteração e sem a lista de convites.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/web-invitation-acceptance-mobile.light.png"><img src="../assets/screenshots/web-invitation-acceptance-mobile.light.png" width="260" alt="Aceite de convite em 390 px, para quem já tem sessão: título 'Aceitar convite'; o texto diz com que conta a pessoa entrou e que, ao aceitar, ela passa a participar da organização que enviou o convite, com o papel definido por quem convidou; a nota diz que o convite vale para o e-mail que o recebeu e só pode ser usado uma vez; botões 'Aceitar convite' e 'Agora não'."></a>
      <br><sub>Convite aberto pelo link, em 390 px. Abrir não aceita nada, e o token fica na parte do endereço que o navegador não envia ao servidor.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/web-invitation-accepted-mobile.light.png"><img src="../assets/screenshots/web-invitation-accepted-mobile.light.png" width="260" alt="Depois do aceite, em 390 px: página de Vértice Serviços Empresariais com a navegação da organização, em uma fileira que rola para o lado (Visão geral, Projetos e Membros à vista), o botão 'Novo projeto' e o cartão 'Primeiros passos', '0 de 2 feitos': criar um projeto, com a orientação de pedir para participar se ele já existe, e escrever as primeiras tarefas. Sobre o fim da página, o aviso 'Convite aceito', que diz que a pessoa agora participa de Vértice Serviços Empresariais como Gestor."></a>
      <br><sub>Depois do aceite: a pessoa chega à organização que convidou, com o papel recebido.</sub>
    </td>
  </tr>
</table>

## Contratar o PRO

A contratação acontece em um provedor de testes: nenhum dinheiro se move. O QR Code e o código Pix das imagens são simulados e não pagam nada.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-plan.webp"><img src="../assets/screenshots/demo-plan.webp" alt="Plano e consumo da Aurora Digital em 1440 px: limite de 50 projetos, 7 em uso e 43 vagas. Um cartão violeta mostra o plano PRO em vigor, com início e fim e a frase de que não há renovação automática. Abaixo, a comparação entre FREE e PRO."></a>
      <br><sub>Plano e consumo, com o PRO em vigor depois de um pagamento de testes.</sub>
    </td>
    <td colspan="2" valign="top" align="center">
      <a href="../assets/screenshots/web-plan-and-usage.light.png"><img src="../assets/screenshots/web-plan-and-usage.light.png" width="720" alt="Página 'Plano e consumo' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', 'Membros', 'Plano', esta marcada, 'Auditoria' e 'Configurações'. No cartão 'Consumo', três números: limite do plano, 5; em uso, 5, na organização inteira; vagas disponíveis, 0, com um sinal de atenção e 'Nenhum projeto novo pode ser criado'; abaixo, o medidor cheio e o aviso de que arquivar um projeto que não esteja mais em uso libera a vaga. Ao lado, 'Plano em vigor': FREE, validade 'Sem prazo'. O cartão 'FREE e PRO' compara os dois numa tabela, com a coluna do FREE marcada 'Em vigor': até 5 e até 50 projetos ativos; sem custo e R$ 49,90; pagamento único, sem renovação automática, no PRO; sem prazo e 30 dias a partir da confirmação do pagamento; e, no fim do período, a volta ao FREE com projetos, dados e histórico preservados. Em seguida, 'Contratação do PRO' diz que o pagamento é único, de R$ 49,90, e que os 30 dias começam na confirmação, com o botão 'Contratar o PRO' e a nota de que nenhum dinheiro real é cobrado nesta versão. Por fim, o cartão 'Pagamentos', visível apenas para o Proprietário, ainda sem nenhum."></a>
      <br><sub>Plano e consumo, com o FREE no limite. O Proprietário contrata o PRO a partir daqui. <a href="../assets/screenshots/web-plan-mobile.light.png">Para quem é Membro, em 390 px</a>.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-checkout-purchase.light.png"><img src="../assets/screenshots/web-checkout-purchase.light.png" alt="Página 'Contratar o PRO' da Agência Lume Digital em 1440 px, vista pela proprietária: o caminho de volta para Plano e consumo, o título e a faixa 'Ambiente de demonstração', que diz que nenhum dinheiro se move e pede que não se informem dados verdadeiros. No cartão 'Pagamento', os meios que o provedor simulado oferece, Pix, este marcado, cartão de débito e cartão de crédito, cada um com uma frase; o campo 'CPF ou CNPJ de quem paga', vazio, com a explicação de que o Nexus não guarda o dado e um exemplo fictício para usar; o botão 'Gerar Pix de R$ 49,90'; e o aviso de que sair da página não cancela a cobrança. Ao lado, o 'Resumo': organização, plano, período de 30 dias a partir da confirmação, cobrança única e o total de R$ 49,90."></a>
      <br><sub>Contratação do PRO no ambiente de demonstração: o que se compra, quanto custa e com que meio. Nenhum dinheiro se move.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-checkout-pix.light.png"><img src="../assets/screenshots/web-checkout-pix.light.png" alt="A mesma página depois de gerar o Pix, em 1440 px: o cartão 'Aguardando o pagamento' diz que, neste ambiente, o resultado é definido pelo provedor de testes e que a página se atualiza sozinha. O QR Code tem a legenda 'Demonstração: não pode ser pago.'; ao lado, 'Pix Copia e Cola' com um código que começa por 'PIX SIMULADO - SEM VALOR', o botão 'Copiar código' e o prazo, com a hora e a contagem de 30 minutos. Abaixo, plano, valor, meio, data e código da cobrança, os botões 'Verificar agora' e 'Voltar a Plano e consumo', e o quadro 'Quer pagar de outra forma?', que explica por que outro meio só é liberado depois de cerca de 32 minutos."></a>
      <br><sub>Pix simulado à espera do pagamento: QR Code, copia e cola e prazo. Recarregar a página volta a esta cobrança. <a href="../assets/screenshots/web-checkout-pix-mobile.light.png">Em 390 px</a>.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-checkout-credit-card.light.png"><img src="../assets/screenshots/web-checkout-credit-card.light.png" alt="A mesma página com o cartão de crédito escolhido, em 1440 px, na aplicação configurada para o PagBank: a faixa 'Ambiente de testes do PagBank' pede que não se use um cartão verdadeiro. Os meios são Pix e cartão de crédito. Abaixo, 'Dados do cartão', com os campos vazios: número, validade, código de segurança e nome impresso; a frase de que o cartão é cifrado neste navegador e de que o Nexus não recebe nem guarda o número; o campo 'CPF ou CNPJ de quem paga'; e o botão 'Pagar R$ 49,90 com cartão de crédito'."></a>
      <br><sub>Cartão de crédito, com um servidor local no lugar do PagBank. O cartão é cifrado no navegador. Não é homologação: nada chegou ao PagBank.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-checkout-confirmed.light.png"><img src="../assets/screenshots/web-checkout-confirmed.light.png" alt="A mesma página depois da confirmação, em 1440 px: o cartão 'Pagamento confirmado', com um sinal verde, diz até quando o PRO está em vigor, e o QR Code não está mais na tela. Abaixo, plano, valor de R$ 49,90, meio, data e código da cobrança, e os botões 'Ver plano e consumo' e 'Ir para projetos'."></a>
      <br><sub>"Pagamento confirmado" só aparece quando a API diz que foi confirmado.</sub>
    </td>
  </tr>
  <tr>
    <td colspan="2" valign="top" align="center">
      <a href="../assets/screenshots/web-plan-pro-and-payments.light.png"><img src="../assets/screenshots/web-plan-pro-and-payments.light.png" width="720" alt="Página 'Plano e consumo' depois da contratação, em 1440 px: limite de 50 projetos ativos, 5 em uso e 45 vagas; 'Plano em vigor' com PRO, as datas de início e de fim e a nota de que não há renovação automática; a tabela com a coluna do PRO marcada 'Em vigor'; o texto de que uma nova contratação só é possível depois do fim do período; e, no cartão 'Pagamentos', uma linha: PRO por 30 dias, R$ 49,90, Pix, com as datas da contratação e da confirmação e o selo 'Pago'."></a>
      <br><sub>O PRO em vigor e o histórico de pagamentos, depois da contratação acima.</sub>
    </td>
  </tr>
</table>

## Comprovar o que foi feito

A trilha de auditoria não pode ser alterada nem apagada pela aplicação.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-audit.webp"><img src="../assets/screenshots/demo-audit.webp" alt="Auditoria da Aurora Digital em 1440 px: filtros por recurso, ação e período e, abaixo, os eventos em frases, com autor, data e o final do identificador da tarefa, cada um com o link do histórico daquele item."></a>
      <br><sub>Auditoria: quem fez o quê e quando.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/web-audit-trail.light.png"><img src="../assets/screenshots/web-audit-trail.light.png" alt="Página 'Auditoria' da Agência Lume Digital em 1440 px, vista pela proprietária: navegação da organização com 'Visão geral', 'Projetos', 'Membros', 'Plano', 'Auditoria', esta marcada, e 'Configurações'; o texto 'O que foi feito nesta organização, por quem e quando. A aplicação não altera nem apaga nenhum registro.'. No cartão 'Histórico', a nota de que só proprietários e administradores veem, de que os nomes das pessoas são os atuais e de que projetos, tarefas e convites aparecem pelo final do identificador; os filtros 'Recurso', 'Ação', 'De' e 'Até', com os botões 'Filtrar' e 'Limpar filtros'; e os sete primeiros eventos, em uma linha do tempo: 'Você concluiu uma tarefa', 'Você mudou a situação de uma tarefa', três vezes 'Você criou uma tarefa', 'Você alterou o papel de uma pessoa, de Administrador para Membro' e 'Carla Synthetic editou uma tarefa', cada um com data, hora, de quem ou do que trata e o link para o histórico dele."></a>
      <br><sub>Auditoria: quem fez o quê e quando, com filtros por recurso, ação e período. <a href="../assets/screenshots/web-audit-project-history-mobile.light.png">O histórico de um só projeto, em 390 px</a>.</sub>
    </td>
  </tr>
</table>

## No telefone

As mesmas páginas, com alvos de toque de pelo menos 44 px.

<table>
  <tr>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/demo-dashboard-phone.webp"><img src="../assets/screenshots/demo-dashboard-phone.webp" width="300" alt="Visão geral da Aurora Digital em 390 px: cabeçalho com a marca e o seletor de organização, a fileira de seções e o cartão da organização, seguido pelos números."></a>
      <br><sub>Visão geral no telefone.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/demo-projects-phone.webp"><img src="../assets/screenshots/demo-projects-phone.webp" width="300" alt="Projetos da Aurora Digital em 390 px: título, botão Novo projeto e o uso do plano PRO, 7 de 50 projetos ativos."></a>
      <br><sub>Projetos no telefone.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/demo-board-phone.webp"><img src="../assets/screenshots/demo-board-phone.webp" width="300" alt="Tarefas do projeto Portal do cliente em 390 px: botão Nova tarefa, filtros por responsável e situação, a escolha entre quadro e lista, e as tarefas em lista, com prazo, responsável e situação."></a>
      <br><sub>Tarefas no telefone: abre em lista.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/demo-plan-phone.webp"><img src="../assets/screenshots/demo-plan-phone.webp" width="300" alt="Plano e consumo em 390 px: o cartão violeta do plano PRO em vigor, com início e fim, e a frase de que não há renovação automática."></a>
      <br><sub>Plano no telefone.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/web-entry-page-mobile.light.png"><img src="../assets/screenshots/web-entry-page-mobile.light.png" width="260" alt="Primeira tela da landing page em 390 px de largura: o cabeçalho fica só com a marca e o botão Entrar, a faixa 'Ambiente de demonstração' ocupa três linhas acima do título, o título e o texto passam a uma coluna sem rolagem horizontal, os botões Entrar e Conhecer os recursos ocupam a largura da tela e, abaixo deles, vêm a nota sobre o plano FREE e o começo de uma tela do produto."></a>
      <br><sub>A landing page em 390 px, ao abrir.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/web-tasks-mobile.light.png"><img src="../assets/screenshots/web-tasks-mobile.light.png" width="260" alt="Tarefas de um projeto em 390 px, vistas por Bruno Synthetic, que é Membro: o filtro 'Responsável' em 'Minhas tarefas', o filtro 'Situação', a lista marcada e a nota de que, com o papel de membro, a pessoa muda a situação das tarefas atribuídas a ela e as demais alterações ficam com quem administra o projeto. Três tarefas atribuídas a ele, uma abaixo da outra, com prazo, situação e o botão do próximo passo: Iniciar, Concluir e Reabrir. Não há botão 'Nova tarefa'."></a>
      <br><sub>Quem é Membro, no telefone: as próprias tarefas, e só a situação delas para mudar.</sub>
    </td>
  </tr>
</table>

## Quando algo falha

Cada falha diz o que aconteceu e qual é o próximo passo.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-error-page-unavailable.light.png"><img src="../assets/screenshots/web-error-page-unavailable.light.png" alt="Página 'O Nexus não conseguiu atender agora' em 1440 px: cabeçalho só com a marca; no centro, um ícone de nuvem cortada, o título, a explicação de que o serviço está indisponível ou recebeu pedidos demais em pouco tempo e que é preciso aguardar alguns instantes e atualizar a página, o pedido de informar o código de suporte a quem administra o serviço se o problema continuar, o botão 'Ir para o início' e, abaixo, o código de suporte."></a>
      <br><sub>Quando a aplicação não pode atender, quem navega recebe uma página, e não JSON, com o mesmo status e um código que localiza a ocorrência no log. <a href="../assets/screenshots/web-error-page-not-found.light.png">Um endereço que não existe</a>.</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/web-error-page-sign-in-failed-mobile.light.png"><img src="../assets/screenshots/web-error-page-sign-in-failed-mobile.light.png" width="260" alt="Página 'Não foi possível concluir a entrada' em 390 px: cabeçalho só com a marca; o ícone de entrada, o título, as situações em que isso acontece (pedido de entrada expirado, cancelado ou já usado, sessão anterior terminada, serviço de entrada indisponível), o pedido de informar o código de suporte se o problema continuar, os botões 'Entrar novamente' e 'Ir para o início' e o código de suporte em duas linhas."></a>
      <br><sub>Um login que não terminou, em 390 px: as causas comuns, sem dizer qual foi, e um login novo.</sub>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-session-ended.light.png"><img src="../assets/screenshots/web-session-ended.light.png" alt="Aviso de sessão encerrada sobre a página de referência, em 1440 px: título 'Sua sessão terminou', a explicação de que entrar em uma nova aba preserva o que foi feito na página, e os botões 'Ir para a página de entrada' e 'Entrar em nova aba'."></a>
      <br><sub>Sessão encerrada no meio do trabalho: entrar em outra aba preserva a página (resposta simulada, na referência do Design System).</sub>
    </td>
    <td width="50%" valign="top" align="center">
      <a href="../assets/screenshots/web-session-ended-inside-dialog-mobile.light.png"><img src="../assets/screenshots/web-session-ended-inside-dialog-mobile.light.png" width="260" alt="O aviso de sessão encerrada em 390 px, desenhado dentro de um diálogo 'Novo projeto' que já estava aberto: o campo 'Nome do projeto' continua preenchido logo abaixo do aviso."></a>
      <br><sub>O mesmo aviso dentro de um diálogo já aberto, em 390 px: o que foi digitado continua à vista.</sub>
    </td>
  </tr>
</table>

## Operar com evidência

Os mesmos dados, vistos por quem opera: painéis do Grafana com a massa de demonstração e uma carga
sintética de 20 requisições por segundo.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-observability.webp"><img src="../assets/screenshots/demo-observability.webp" alt="Painel 'Saúde e RED por rota' no Grafana, com a aplicação sob carga sintética: 21 requisições por segundo, 0% de erros 5xx, p95 das leituras em 2,84 ms e 10,5 minutos no ar; abaixo, a taxa por rota estabilizada, os erros por rota e status, a latência por rota caindo depois do aquecimento, a pilha de observabilidade no ar e nenhuma telemetria perdida."></a>
      <br><sub>Saúde da aplicação: tráfego, erros e latência, rota a rota.</sub>
    </td>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/demo-observability-payments.webp"><img src="../assets/screenshots/demo-observability-payments.webp" alt="Painel 'Pagamentos' no Grafana, com o provedor simulado: nenhum pagamento negado depois de confirmado, nenhum dinheiro sem tratamento, nenhum pagamento sem resultado e nenhum em aberto; aprovação de 100%, recusa e expiração de 0% e dois PRO ativados em 24 horas; abaixo, os desfechos por meio de pagamento, o tempo até a confirmação, o dinheiro que não serviu, por motivo, e as perguntas feitas ao provedor."></a>
      <br><sub>Pagamentos: desfechos, tempo até a confirmação e o que espera por uma pessoa (provedor simulado; nenhum dinheiro se moveu).</sub>
    </td>
  </tr>
</table>

## Por dentro da interface

A referência do Design System é uma ferramenta de desenvolvimento e não faz parte do produto.

<table>
  <tr>
    <td width="50%" valign="top">
      <a href="../assets/screenshots/web-design-system-components.light.png"><img src="../assets/screenshots/web-design-system-components.light.png" alt="Referência do Design System do Nexus: botões em todas as variações e estados, campos de formulário com validação de erro e de sucesso, um formulário com envio simulado, badges de situação de tarefa, avatares, os quatro tipos de alerta, uma tabela de tarefas com trilha de navegação e uma lista paginada."></a>
      <br><sub>Referência do Design System (ferramenta de desenvolvimento; os dados mostrados são fictícios).</sub>
    </td>
  </tr>
</table>

## Veja também

- [Interface web](../architecture/WEB_FRONTEND.md): como as telas são construídas, entregues e testadas.
- [Capacidades e situação](CAPABILITIES.md): o que está implementado, em validação e planejado.
- [Jornadas de usuário](USER_JOURNEYS.md): os fluxos que estas telas atendem.
