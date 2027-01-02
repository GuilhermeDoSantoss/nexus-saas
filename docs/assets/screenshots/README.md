# Capturas de tela

Capturas reais do sistema em execução. Esta pasta guarda as imagens, as regras que toda captura
precisa cumprir e a origem de cada uma: a landing page, o login, as telas do produto (criação de
organização, lista e seletor de organizações, dashboard, membros e convites, aceite de convite,
organização suspensa, projetos e tarefas, plano e consumo, contratação do PRO com pagamento de testes,
auditoria e configurações), as páginas de erro, a referência do Design System, os estados dos
componentes que conversam com a API e a observabilidade. Para vê-las por jornada, abra
[o Nexus em telas](../../product/VISUAL_TOUR.md).

As capturas da landing page são da página real. As telas do produto que aparecem dentro dela são
capturas da própria interface, com dados de exemplo e as respostas do backend simuladas, refeitas por
`npm run images:landing` ([interface web](../../architecture/WEB_FRONTEND.md), seção 3.1). As desta
pasta são outras: vêm do sistema em execução, com o backend, o banco e o Keycloak reais.

> **English summary:** Real captures of the running system, with the policy each one must follow:
> synthetic data only, no secret or personal data, and a recorded origin (commit, how it was
> produced, date) for each image. They show the landing page, sign-in, the product screens
> (organization creation, list and switcher, dashboard, members and invitations, invitation acceptance,
> suspended organization, projects, tasks, plan and usage, purchase of the PRO plan with a test payment
> provider, audit trail, settings), the error pages, the Design System reference and the states of the
> data components.

## Regras

1. **Só captura real.** A imagem mostra o sistema em execução, no commit registrado. Não se usa
   maquete, montagem, imagem gerada por modelo de IA nem captura de outro produto.
2. **Só dados sintéticos.** As organizações são as fictícias do projeto (Agência Lume Digital e
   Vértice Serviços Empresariais) ou as da massa de demonstração (Aurora Digital, Horizonte Tecnologia
   e Atlas Engenharia), criada por [`scripts/demo-data.sh`](../../../scripts/demo-data.sh).
3. **Nada sensível na imagem.** Antes de versionar, confira que não aparecem token, cookie,
   senha, chave, valor do `.env`, e-mail real, nome de pessoa real, endereço interno ou dado de
   pagamento. Na dúvida, refaça a captura; não se borra uma imagem para aproveitá-la.
4. **Origem registrada.** Cada captura entra na tabela abaixo com o commit, o comando ou a
   jornada que a produziu e a data. Resultado de teste ou de pipeline só é capturado de uma
   execução real, com o identificador da execução.
5. **Tema claro e escuro quando a tela tiver os dois.** Nome do arquivo:
   `<capacidade>-<o-que-mostra>.<light|dark>.png`, em minúsculas e com hífen. As da massa de
   demonstração começam por `demo-`, são WebP e não levam o tema no nome: a interface tem um só.
6. **Texto alternativo obrigatório** onde a imagem for usada, descrevendo o que ela demonstra.
7. **Captura desatualizada é defeito de documentação.** Mudou a tela, refaz a captura na mesma
   entrega.

## Capturas previstas

Cada linha passa a existir quando a capacidade correspondente estiver executável. Os
identificadores são os do [checklist](../../PROJECT_CHECKLIST.md).

| Captura | Depende de |
|---|---|
| Contratação no sandbox do PagBank | `PAY-11` |
| Traces de uma requisição | `OBS-03` |
| Execução do pipeline no GitHub Actions | `FND-08` (pode ser capturada desde já; ainda não foi) |
| Teste de concorrência de quota | `ENT-03` |
| Evidência de isolamento entre organizações | `ISO-05` |

## Capturas existentes

Todas em densidade 2 (`deviceScaleFactor: 2`), Chromium do Playwright 1.63.0, idioma `pt-BR`.
"Commit" é o commit do código que estava em execução; as imagens foram versionadas no commit
seguinte, de documentação.

| Arquivo | O que demonstra | Commit | Como foi produzida | Data |
|---|---|---|---|---|
| `web-entry-page.light.png` | Landing page (`/`) em 1440 px, primeira tela: cabeçalho, aviso "Ambiente de demonstração", apresentação e as imagens do produto: o dashboard no computador e, à frente, as tarefas no telefone | `937bf4a` | Ambiente do Compose recriado com volume novo (`docker compose down --volumes`), imagem construída com o jar e o build da interface desse commit e `docker compose up --detach --no-build --wait`; `page.goto('/')` e captura da área visível, viewport de 1440 × 900 | 2027-01-02 |
| `web-entry-page-mobile.light.png` | A mesma primeira tela em 390 px de largura | `937bf4a` | Idem, com viewport de 390 × 844 | 2027-01-02 |
| `web-landing-page-full.light.png` | A landing page inteira em 1440 px, do cabeçalho ao rodapé. Alta demais para ser incorporada a um documento: é referenciada por link | `937bf4a` | Idem, viewport de 1440 × 900 e captura da página inteira | 2027-01-02 |
| `web-landing-collaboration.light.png` | Seção Colaboração da landing page: os três passos, a imagem da tela de membros e o que cada papel pode fazer | `937bf4a` | Ambiente do Compose com a imagem desse commit. A seção é recortada da página inteira (captura com `fullPage` e `clip` na região da seção): a captura do elemento desenharia o cabeçalho fixo por cima dela | 2027-01-02 |
| `web-landing-plans.light.png` | Seção Planos da landing page: FREE e PRO lado a lado, o selo "Contratação em ambiente de testes" e a nota de que o valor é o da homologação | `937bf4a` | Ambiente do Compose com a imagem desse commit; seção recortada da captura da página inteira | 2027-01-02 |
| `web-sign-in.light.png` | Tela de login do Keycloak com o tema do produto, em português: marca, apresentação e os campos de e-mail ou usuário e senha, vazios | `937bf4a` | Ambiente do Compose, botão "Entrar" da landing page. A página é servida pelo Keycloak, e não pela aplicação; viewport de 1440 × 900 | 2027-01-02 |
| `web-sign-in-mobile.light.png` | A mesma tela em 390 px | `937bf4a` | Idem, viewport de 390 × 844 | 2027-01-02 |
| `web-organization-creation.light.png` | Primeiro acesso: formulário "Crie sua organização" com as boas-vindas, o nome preenchido, o identificador derivado do nome, a ajuda de cada campo e o quadro "O que acontece ao criar" | `937bf4a` | Ambiente do Compose recriado com volume novo (`docker compose down --volumes`), imagem construída com o jar e o build da interface desse commit e `docker compose up --detach --no-build --wait`. Login no Keycloak com a pessoa sintética `ana.synthetic`, que não participava de nenhuma organização e por isso foi levada de `/home` ao formulário; nome "Agência Lume Digital" digitado; viewport de 1440 × 900 | 2027-01-02 |
| `web-organization-created.light.png` | Dashboard de uma organização recém-criada: "Primeiros passos" no lugar dos números, o uso do plano FREE em 0 de 5, o primeiro evento da trilha, papel Proprietário e o aviso "Organização criada" | `937bf4a` | Continuação da jornada: botão "Criar organização". A captura é da página de destino, com as três leituras concluídas e o aviso ainda na tela | 2027-01-02 |
| `web-organization-switcher.light.png` | Seletor de organização aberto no cabeçalho: as duas organizações da pessoa com o papel em cada uma, a atual marcada, e as entradas "Ver todas as organizações" e "Nova organização" | `937bf4a` | Continuação: a pessoa sintética `bruno.synthetic` criou "Vértice Serviços Empresariais" pelo formulário e convidou a primeira como Gestor, pela tela de membros; depois do aceite, página da Agência Lume Digital com o seletor aberto | 2027-01-02 |
| `web-invitation-acceptance-mobile.light.png` | Aceite de convite em 390 px, para quem já tem sessão: com que conta a pessoa entrou, o que acontece ao aceitar, a nota de que o convite vale para o e-mail que o recebeu e só uma vez, e os botões "Aceitar convite" e "Agora não" | `937bf4a` | Continuação: link do convite aberto numa página de 390 × 844 do navegador em que `ana.synthetic` tinha sessão. Abrir o link não aceita nada | 2027-01-02 |
| `web-invitation-accepted-mobile.light.png` | Depois do aceite, em 390 px: página da organização que convidou, com a navegação da organização, os primeiros passos de quem é Gestor e o aviso "Convite aceito" | `937bf4a` | Continuação: botão "Aceitar convite" | 2027-01-02 |
| `web-organizations.light.png` | Lista "Suas organizações" com duas organizações: o papel da pessoa em cada uma e a entrada para criar outra | `937bf4a` | Continuação: a mesma pessoa, antes da suspensão; viewport de 1440 × 900 | 2027-01-02 |
| `web-organizations-suspended.light.png` | Lista "Suas organizações" com uma organização suspensa: ela continua na lista, com o selo "Suspensa" e a explicação de que os dados estão preservados | `937bf4a` | Continuação: "Vértice Serviços Empresariais" foi suspensa por um operador de plataforma cadastrado só para a captura, pelo procedimento do [runbook](../../operations/runbooks/organization-suspension.md) (`change_organization_status`, motivo `CUSTOMER_REQUEST`); o operador foi desativado em seguida. Sessão de `ana.synthetic` retomada, viewport de 1440 × 900 | 2027-01-02 |
| `web-organization-suspended.light.png` | Página de uma organização suspensa: nenhum dado dela, o que a suspensão significa e quem pode reativar, e a saída "Ver suas organizações" | `937bf4a` | Idem, no endereço da organização suspensa (a API responde `403 tenant.suspended`) | 2027-01-02 |
| `web-organization-overview-mobile.light.png` | O dashboard em 390 px, como a proprietária vê: cabeçalho com o seletor abreviado, os quatro números em duas colunas e o começo do andamento das tarefas | `937bf4a` | Idem, organização ativa, viewport de 390 × 844, área visível | 2027-01-02 |
| `web-invitation-creation.light.png` | Diálogo "Convidar pessoa" sobre a página de membros: e-mail da pessoa, os cinco papéis com a descrição de cada um, Gestor escolhido, e a nota de que o Nexus não envia e-mail e de que o link vem no passo seguinte, uma única vez | `937bf4a` | Mesma jornada: `bruno.synthetic`, proprietário de "Vértice Serviços Empresariais", abre a página de membros, aciona "Convidar pessoa" e preenche o formulário com o endereço da pessoa sintética `ana.synthetic`; a captura é feita antes do envio, viewport de 1440 × 900. O passo seguinte do diálogo, que mostra o link, não é capturado: o link carrega o token do convite (regra 3) | 2027-01-02 |
| `web-members-and-invitations.light.png` | Página de membros como a proprietária vê: as três pessoas da organização com papel, data de entrada e os botões de cada linha (a própria pessoa marcada com "Você"), o filtro de ativos e removidos, e a lista de convites com um pendente (com a data e a hora em que vence e o botão "Revogar"), um revogado e dois aceitos | `937bf4a` | Mesma jornada: `ana.synthetic`, proprietária da "Agência Lume Digital", convidou pela tela `bruno.synthetic` como Administrador e `carla.synthetic` como Gestor, e cada um aceitou com a sua conta; emitiu mais dois convites, para endereços sintéticos que não pertencem a ninguém (`example.test`), e revogou um deles pela tela. Página recarregada, para não haver aviso na tela, e captura da página inteira, viewport de 1440 × 900 | 2027-01-02 |
| `web-member-role-change.light.png` | Diálogo "Alterar o papel" de uma pessoa: os cinco papéis com a descrição de cada um, Leitor escolhido, e o quadro "O que mais muda" com a consequência (tarefas abertas em projetos ativos ficam sem responsável) | `937bf4a` | Continuação: botão "Alterar papel" na linha de Carla Synthetic, papel Leitor escolhido; o diálogo foi cancelado depois da captura, e o papel não mudou | 2027-01-02 |
| `web-members-mobile.light.png` | A página de membros em 390 px: navegação da organização, botão "Convidar pessoa" e a lista de pessoas com o papel e os botões de cada linha abaixo do nome | `937bf4a` | Continuação: a mesma página, na sessão de `ana.synthetic`, viewport de 390 × 844, área visível | 2027-01-02 |
| `web-members-manager-view.light.png` | A página de membros para quem é Gestor: a lista de pessoas com os papéis, sem botões de alteração e sem "Convidar pessoa"; o cartão "Convites" explica quem convida e altera papéis | `937bf4a` | Continuação: a mesma página na sessão de `carla.synthetic`, que é Gestor na organização; viewport de 1440 × 900 | 2027-01-02 |
| `web-project-creation.light.png` | Diálogo "Novo projeto" sobre a página de projetos: nome e descrição preenchidos, a ajuda de cada campo, e os avisos dos três projetos criados logo antes | `937bf4a` | Mesma jornada: `ana.synthetic`, proprietária da "Agência Lume Digital", criou pela tela "Site institucional 2026", "Integração com o ERP" e "Campanha de lançamento", e a captura é feita com o formulário do quarto projeto preenchido, antes do envio; viewport de 1440 × 900 | 2027-01-02 |
| `web-projects-and-plan-usage.light.png` | Página de projetos como a proprietária vê: quatro projetos com a situação de cada um (três ativos e um arquivado) e o uso do plano FREE, 3 de 5 projetos ativos, em texto e no medidor | `937bf4a` | Continuação: "Site institucional 2026" foi arquivado na página dele, e a lista foi aberta de novo. A jornada para se o uso do plano não for exatamente "3 de 5 projetos ativos" | 2027-01-02 |
| `web-project-participants-addition.light.png` | Diálogo "Adicionar participantes": a confirmação da pessoa que acabou de entrar, quem já participa e quem ainda pode ser adicionado | `937bf4a` | Continuação: página de "Portal do cliente", botão "Adicionar participantes" e "Adicionar" na linha de Bruno Synthetic; a captura é feita depois da resposta da API | 2027-01-02 |
| `web-project-details.light.png` | Página de um projeto como a proprietária vê: situação, data, descrição, os botões de alteração, a seção de tarefas com o quadro ainda vazio e o começo da lista de participantes | `937bf4a` | Continuação: Carla Synthetic também adicionada, e a página aberta de novo | 2027-01-02 |
| `web-project-version-conflict.light.png` | Conflito de edição entre duas pessoas: o salvamento recusado, o que foi digitado mantido no campo, o nome atual mostrado no mesmo diálogo e a escolha entre salvar de novo e usar a versão atual | `937bf4a` | Continuação: com o diálogo de edição de `ana.synthetic` aberto e o nome já digitado, `carla.synthetic`, com o papel Gestor e participante do projeto, salvou outro nome na sessão dela. O salvamento de `ana.synthetic` recebeu `412` da API. Nada é simulado; o diálogo foi cancelado depois da captura | 2027-01-02 |
| `web-project-history.light.png` | O fim da página de um projeto como a proprietária vê: participantes e, abaixo, o histórico com a criação, as duas entradas e a edição feita por outra pessoa, cada registro com autor, data e hora | `937bf4a` | Continuação: depois do conflito de edição, a página de "Portal de autoatendimento" recarregada e rolada até o histórico; viewport de 1440 × 900. A jornada para se o histórico não tiver os quatro registros | 2027-01-02 |
| `web-project-history-mobile.light.png` | O mesmo histórico em 390 px, abaixo dos participantes | `937bf4a` | Continuação: a mesma página em viewport de 390 × 844, área visível, rolada até o histórico | 2027-01-02 |
| `web-project-archived-mobile.light.png` | Projeto arquivado em 390 px: a nota de que ele fica só para consulta e não conta no limite, nenhum botão de alteração, mesmo para a proprietária, e o começo das tarefas, que continuam disponíveis para consulta | `937bf4a` | Continuação: página de "Site institucional 2026", viewport de 390 × 844, área visível | 2027-01-02 |
| `web-projects-mobile.light.png` | Página de projetos em 390 px com o plano no limite: 5 de 5 projetos ativos, o que libera uma vaga e o que o PRO permite, texto que só o proprietário lê | `937bf4a` | Continuação: mais dois projetos criados pela tela; viewport de 390 × 844, área visível | 2027-01-02 |
| `web-project-creation-plan-limit.light.png` | Criação recusada pelo limite do plano: a API recusa o sexto projeto ativo, e o diálogo diz que nada foi criado, o que libera uma vaga e o limite do PRO, sem perder o que foi digitado | `937bf4a` | Continuação: com cinco projetos ativos, envio de um sexto, "Central de relatórios", que recebeu `409 entitlements.quota_exceeded`; viewport de 1440 × 900 | 2027-01-02 |
| `web-task-creation.light.png` | Diálogo "Nova tarefa" sobre a página do projeto: título, descrição, responsável e prazo preenchidos, com a ajuda de cada campo; atrás, o quadro com as seis tarefas criadas antes, todas em "A fazer" | `937bf4a` | Continuação da jornada, no projeto "Campanha de lançamento", com `bruno.synthetic` e `carla.synthetic` como participantes: seis tarefas criadas pela tela, e a captura é feita com o formulário da sétima preenchido, antes do envio; viewport de 1440 × 900 | 2027-01-02 |
| `web-tasks-board.light.png` | Tarefas do projeto no quadro, como a proprietária vê: as cinco situações com o número de tarefas de cada uma, prazo, responsável, a marca de atrasada e o botão do passo mais comum | `937bf4a` | Continuação: as situações foram mudadas pela tela, uma a uma; a tarefa atrasada tem como prazo o dia anterior ao da captura. Os prazos da jornada são contados a partir do dia em que ela roda | 2027-01-02 |
| `web-tasks-list.light.png` | As mesmas sete tarefas na lista, com os filtros por responsável e situação e os mesmos botões do quadro | `937bf4a` | Continuação: "Lista" escolhida na mesma página. Os prazos da jornada são contados a partir do dia em que ela roda | 2027-01-02 |
| `web-task-details.light.png` | Diálogo de uma tarefa em andamento e atrasada: os dados dela, as quatro mudanças que o ciclo de vida permite e o botão de edição | `937bf4a` | Continuação: volta ao quadro e clique no título da tarefa. Os prazos da jornada são contados a partir do dia em que ela roda | 2027-01-02 |
| `web-task-version-conflict.light.png` | Conflito de edição de uma tarefa: o salvamento recusado, o prazo atual mostrado no mesmo diálogo e a escolha entre salvar de novo e usar a versão atual | `937bf4a` | Continuação: com o diálogo de edição de `ana.synthetic` aberto e o prazo já alterado, `carla.synthetic`, Gestor e participante, salvou outro prazo na sessão dela. O salvamento de `ana.synthetic` recebeu `412` da API. Nada é simulado; o diálogo foi cancelado depois da captura. Os prazos da jornada são contados a partir do dia em que ela roda | 2027-01-02 |
| `web-tasks-mobile.light.png` | As tarefas do projeto em 390 px para quem é Membro: "Minhas tarefas", a nota do que esse papel muda e o botão do próximo passo de cada uma | `937bf4a` | Continuação: `bruno.synthetic` passou de Administrador a Membro pela tela de membros e abriu, na sessão dele, a lista das tarefas atribuídas a ele; viewport de 390 × 844, área visível. Os prazos da jornada são contados a partir do dia em que ela roda | 2027-01-02 |
| `web-dashboard.light.png` | Dashboard da organização como a proprietária vê: quatro números, o andamento das tarefas em barra e em lista, os oito últimos eventos, o uso do plano no limite, papel e dados da organização | `937bf4a` | Fim da mesma jornada: mais três tarefas criadas pela tela em "Integração com o ERP", uma delas atrasada e outra concluída; viewport de 1440 × 900, página inteira. A jornada para se os quatro números não forem 5, 7, 1 e 3 | 2027-01-02 |
| `web-dashboard-member-view.light.png` | O mesmo dashboard para quem é Membro: os números só dos dois projetos de que participa, sem atividades recentes e sem os botões de criação | `937bf4a` | Continuação: a mesma página na sessão de `bruno.synthetic`, que não participa de "Integração com o ERP"; viewport de 1440 × 900. A jornada para se os números não forem 2, 5, 0 e 3 | 2027-01-02 |
| `web-plan-and-usage.light.png` | Página do plano como a proprietária vê, com o FREE no limite: o plano em vigor, os três números do consumo e o que libera uma vaga, FREE e PRO lado a lado, o botão "Contratar o PRO" e o histórico de pagamentos ainda vazio | `937bf4a` | Continuação: a mesma organização na sessão de `ana.synthetic`; viewport de 1440 × 900, página inteira. A jornada para se os três números não forem 5, 5 e 0 | 2027-01-02 |
| `web-plan-mobile.light.png` | A mesma página em 390 px para quem é Membro: os mesmos números, da organização inteira, e quem contrata o PRO | `937bf4a` | Continuação: na sessão de `bruno.synthetic`; viewport de 390 × 844, página inteira. Alta demais para ser incorporada a um documento: é referenciada por link | 2027-01-02 |
| `web-checkout-purchase.light.png` | Contratação do PRO com o provedor simulado: o aviso de demonstração, os meios de pagamento, o documento de quem paga, ainda vazio, e o resumo com o total | `937bf4a` | Fim da mesma jornada: `ana.synthetic` segue o botão "Contratar o PRO" da página do plano; viewport de 1440 × 900, página inteira. O único documento sugerido é o exemplo que a Receita Federal publica para o CNPJ com letras | 2027-01-02 |
| `web-checkout-pix.light.png` | Pix simulado à espera do pagamento: QR Code, copia e cola, prazo, situação da cobrança e a explicação da espera para trocar de meio | `937bf4a` | Continuação: envio do formulário com o documento de exemplo. O código começa por "PIX SIMULADO - SEM VALOR" e não pode ser pago | 2027-01-02 |
| `web-checkout-pix-mobile.light.png` | A mesma cobrança em 390 px. Alta demais para ser incorporada a um documento: é referenciada por link | `937bf4a` | A mesma página, redimensionada para 390 × 844, página inteira | 2027-01-02 |
| `web-checkout-confirmed.light.png` | O desfecho: "Pagamento confirmado", com a data até a qual o PRO vale | `937bf4a` | Continuação: a reconciliação pergunta ao provedor simulado, que responde que foi pago, e a página descobre sozinha | 2027-01-02 |
| `web-plan-pro-and-payments.light.png` | Página do plano com o PRO em vigor: 5 de 50 projetos, o período de 30 dias e o pagamento no histórico | `937bf4a` | Continuação: página do plano depois da confirmação; viewport de 1440 × 900, página inteira | 2027-01-02 |
| `web-checkout-credit-card.light.png` | Formulário do cartão de crédito, vazio, como a tela o mostra quando o provedor é o PagBank | `937bf4a` | A mesma imagem em outro ambiente de volume novo, configurada para o PagBank com o endereço de um servidor local que responde como a documentação do provedor. O arquivo da biblioteca do PagBank também foi trocado por um substituto: **nada chegou ao PagBank**. Viewport de 1440 × 900, página inteira | 2027-01-02 |
| `web-audit-trail.light.png` | Histórico da organização como a proprietária vê: os filtros por recurso, ação e período e os eventos mais recentes, cada um com quem fez, o que fez, quando e o caminho para o histórico do item | `937bf4a` | Continuação: a mesma organização, depois das telas de tarefas; viewport de 1440 × 900. A jornada para se a primeira página não tiver 25 eventos. No Chromium completo, com a mesma sessão (ver abaixo) | 2027-01-02 |
| `web-audit-project-history-mobile.light.png` | O histórico de um só projeto em 390 px: a nota que diz de qual projeto é e o que não entra, os filtros em uma coluna e os dois eventos, de pessoas diferentes | `937bf4a` | Continuação: o endereço do histórico do projeto que Carla Synthetic editou no conflito de edição; viewport de 390 × 844, página inteira. No Chromium completo, com a mesma sessão (ver abaixo). Alta demais para ser incorporada a um documento: é referenciada por link | 2027-01-02 |
| `web-organization-settings.light.png` | Configurações como a proprietária vê: os dados da organização com o botão "Alterar nome" e a nota do que pode mudar e por quem | `937bf4a` | Continuação: a mesma organização na sessão de `ana.synthetic`; viewport de 1440 × 900 | 2027-01-02 |
| `web-error-page-not-found.light.png` | Página de um endereço que não existe, para quem não tem sessão: o título, o que pode ter acontecido e o caminho para o início. O status da resposta é `401`, o mesmo de um endereço protegido | `937bf4a` | Ambiente do Compose recriado com volume novo, imagem construída com o jar e o build da interface desse commit; endereço `/organizacoes` aberto num navegador sem sessão; viewport de 1440 × 900 | 2027-01-02 |
| `web-error-page-sign-in-failed-mobile.light.png` | Página de um login que não terminou, em 390 px: as situações em que isso acontece, os botões "Entrar novamente" e "Ir para o início" e o código de suporte | `937bf4a` | Idem, endereço de retorno do login aberto com um `state` que nenhuma entrada pendente tem; viewport de 390 × 844. O código é o identificador daquela resposta, sem valor fora do ambiente local | 2027-01-02 |
| `web-error-page-unavailable.light.png` | Página da aplicação que não pode atender: o que aconteceu, o que fazer e o código de suporte | `937bf4a` | Idem, `/home` aberto enquanto vinte e quatro clientes esgotavam o limite de pedidos, com o valor de produção: a resposta foi `429` com `Retry-After: 1`. Os arquivos de estilo vieram do cache do navegador, como acontece com quem já estava usando o produto; viewport de 1440 × 900 | 2027-01-02 |
| `web-design-system-tokens.light.png` | Referência do Design System: marca, cores e tipografia | `937bf4a` | Servidor de desenvolvimento (`npm run dev`), `styleguide.html`, captura da seção de fundamentos | 2027-01-02 |
| `web-design-system-components.light.png` | Referência do Design System: botões, campos, formulário com envio, badges, avatares, alertas, tabela e lista paginada | `937bf4a` | Servidor de desenvolvimento, `styleguide.html`, captura das seções de componentes. Os nomes e tarefas mostrados são fictícios e existem só nessa página | 2027-01-02 |
| `web-form-unknown-outcome.light.png` | Formulário depois de uma alteração que terminou sem confirmação: a mensagem manda conferir antes de repetir e o conteúdo digitado continua no campo | `937bf4a` | Servidor de desenvolvimento, `styleguide.html`, seção do formulário com envio, em 1440 px. A resposta é simulada pela própria página ("Sem resposta: resultado desconhecido"); nenhum servidor foi chamado | 2027-01-02 |
| `web-session-ended.light.png` | Aviso de sessão encerrada como diálogo, com a entrada em outra aba e a ida para a página de entrada | `937bf4a` | Servidor de desenvolvimento, `styleguide.html`, botão "Simular sessão encerrada", viewport de 1440 × 900. A perda de sessão é simulada pela página | 2027-01-02 |
| `web-session-ended-inside-dialog-mobile.light.png` | O mesmo aviso desenhado dentro de um diálogo da página que já estava aberto, entre o título e o corpo, com o campo ainda preenchido | `937bf4a` | Idem, com o diálogo "Novo projeto" aberto e viewport de 390 × 844. O nome digitado é fictício | 2027-01-02 |
| `demo-dashboard.webp` | Visão geral da Aurora Digital, como a proprietária vê: projetos, tarefas, atrasos, membros, andamento e uso do PRO | `937bf4a` | Ambiente do Compose com volume novo, massa de `scripts/demo-data.sh` e `npm run images:demo` (em `frontend/`); viewport de 1440 × 900, gravada com 1920 de largura | 2027-01-02 |
| `demo-dashboard-member.webp` | A mesma página para uma pessoa com papel de Membro: só os projetos de que participa e uma navegação menor | `937bf4a` | Idem | 2027-01-02 |
| `demo-projects.webp` | Projetos da Aurora Digital e o uso do plano PRO | `937bf4a` | Idem | 2027-01-02 |
| `demo-projects-free-limit.webp` | Projetos da Horizonte Tecnologia, com o FREE no limite: 5 de 5 e o aviso que diz como liberar uma vaga | `937bf4a` | Idem | 2027-01-02 |
| `demo-board.webp` | Quadro de tarefas de um projeto, com as cinco situações, uma tarefa atrasada e o próximo passo em cada cartão | `937bf4a` | Idem | 2027-01-02 |
| `demo-members.webp` | Membros da Aurora Digital, com os cinco papéis, e o começo da lista de convites. Nenhum link de convite aparece | `937bf4a` | Idem | 2027-01-02 |
| `demo-plan.webp` | Plano e consumo com o PRO em vigor, depois de um Pix confirmado pelo provedor simulado. Nenhum dinheiro se moveu | `937bf4a` | Idem | 2027-01-02 |
| `demo-audit.webp` | Auditoria da Aurora Digital: filtros e os eventos que a própria massa de demonstração gerou | `937bf4a` | Idem | 2027-01-02 |
| `demo-dashboard-phone.webp` | Visão geral no telefone | `937bf4a` | Idem, viewport de 390 × 844 | 2027-01-02 |
| `demo-projects-phone.webp` | Projetos no telefone | `937bf4a` | Idem, viewport de 390 × 844 | 2027-01-02 |
| `demo-board-phone.webp` | Tarefas no telefone, que abrem em lista | `937bf4a` | Idem, viewport de 390 × 844 | 2027-01-02 |
| `demo-plan-phone.webp` | Plano e consumo no telefone | `937bf4a` | Idem, viewport de 390 × 844 | 2027-01-02 |
| `demo-tour.gif` | Animação de 23 segundos com onze telas: landing page, login, organizações, visão geral, projetos, quadro, uma tarefa iniciada e concluída, membros, plano e auditoria. A senha não aparece | `937bf4a` | O mesmo ambiente, percorrido por um roteiro automático em 1280 × 800. As onze capturas foram reduzidas a 1200 de largura e unidas com uma transição curta; nenhuma foi montada ou retocada | 2027-01-02 |
| `demo-observability.webp` | Painel "Saúde e RED por rota" do Grafana: tráfego, erros, latência e a própria pilha de observabilidade | Esta entrega, antes do commit | Compose com o profile `observability` e volume novo, massa de `scripts/demo-data.sh`, `scripts/observability-demo.sh` e 20 requisições por segundo do k6; Grafana em modo quiosque, últimos 10 minutos, reduzida a 1920 de largura e cortada no fim do último painel | 2027-01-02 |
| `demo-observability-payments.webp` | Painel "Pagamentos" do Grafana: desfechos, tempo até a confirmação e o que espera tratamento. O provedor é o simulado, e nenhum dinheiro se moveu | Esta entrega, antes do commit | Idem, cortada antes da última linha de painéis | 2027-01-02 |

A interface tem só o tema claro; por isso não há variante `.dark` dessas capturas (regra 5).

As capturas das telas do produto saíram de uma única jornada automatizada (Playwright), sobre um
banco vazio e com as pessoas sintéticas do realm local. A jornada para em qualquer erro de página
e em qualquer erro de console que não seja uma das recusas que ela provoca de propósito, escritas no
console pelo próprio navegador: o `403` da organização suspensa, o `412` das duas edições concorrentes
(de um projeto e de uma tarefa) e o `409` do projeto que excede o plano. O nome que aparece no cabeçalho
("Ana Synthetic") é o dessa pessoa sintética, e os demais nomes e endereços de e-mail são das pessoas
sintéticas do realm local ou endereços inventados sob `example.test`, domínio reservado para
exemplos. Todo convite da jornada é emitido pela tela de membros, e o link é lido do diálogo que o
mostra uma única vez: esse diálogo nunca é capturado, os links ficam só na memória do processo que
conduz a jornada e o token fica no fragmento do endereço, que a captura do aceite não mostra. Os
convites aceitos não valem mais; o que ficou pendente existe só no banco local e descartável da
captura, e o link dele não foi guardado.

As capturas `demo-` são outras: saem de `npm run images:demo`, que entra pelo Keycloak com as pessoas da
massa de demonstração e só lê. Os dados vêm da própria API, e não de uma carga direta no banco, então
cada número da tela é o que o backend calculou. Para refazê-las com os mesmos textos, comece de um
volume vazio.

As telas são capturadas no Chromium do Playwright sem janela (`headless shell`), que não traz os textos
em português do próprio navegador e escreveria "dd/mm/yyyy" num campo de data vazio. As duas capturas
`web-` da auditoria, as únicas desse conjunto com o campo vazio, e todas as `demo-` usam o Chromium
completo da mesma versão, que escreve "dd/mm/aaaa", como uma pessoa com o navegador em português vê.
