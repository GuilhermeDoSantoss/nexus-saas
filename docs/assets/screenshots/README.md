# Capturas de tela

Capturas reais do sistema em execução. Esta pasta guarda as imagens, as regras que toda captura
precisa cumprir e a origem de cada uma. Todas são da interface web: a landing page, as primeiras
telas do produto (criação de organização, lista e seletor de organizações, visão geral, membros e
convites, aceite de convite, organização suspensa e projetos), a referência do Design System e os
estados dos componentes que conversam com a API. As demais telas entram conforme forem entregues.

As capturas da landing page são da página real. As duas figuras do produto que aparecem dentro dela
são ilustrações desenhadas em HTML e CSS, rotuladas como tal na própria página (regra 1: a captura
mostra o sistema como ele é, e o sistema, hoje, mostra uma ilustração rotulada). A da lista de membros
e a do projeto continuam ilustrações depois da entrega das telas de membros e de projetos: as
capturas reais delas são as desta pasta.

> **English summary:** Real captures of the running system, with the policy each one must follow:
> synthetic data only, no secret or personal data, and a recorded origin (commit, how it was
> produced, date) for each image. They show the landing page, the first product screens
> (organization creation, list and switcher, overview, members and invitations, invitation acceptance,
> suspended organization, projects), the Design System reference and the states of the data components.

## Regras

1. **Só captura real.** A imagem mostra o sistema em execução, no commit registrado. Não se usa
   maquete, montagem, imagem gerada por modelo de IA nem captura de outro produto.
2. **Só dados sintéticos.** As organizações são as fictícias do projeto (Agência Lume Digital e
   Vértice Serviços Empresariais) ou dados gerados para a demonstração.
3. **Nada sensível na imagem.** Antes de versionar, confira que não aparecem token, cookie,
   senha, chave, valor do `.env`, e-mail real, nome de pessoa real, endereço interno ou dado de
   pagamento. Na dúvida, refaça a captura; não se borra uma imagem para aproveitá-la.
4. **Origem registrada.** Cada captura entra na tabela abaixo com o commit, o comando ou a
   jornada que a produziu e a data. Resultado de teste ou de pipeline só é capturado de uma
   execução real, com o identificador da execução.
5. **Tema claro e escuro quando a tela tiver os dois.** Nome do arquivo:
   `<capacidade>-<o-que-mostra>.<light|dark>.png`, em minúsculas e com hífen.
6. **Texto alternativo obrigatório** onde a imagem for usada, descrevendo o que ela demonstra.
7. **Captura desatualizada é defeito de documentação.** Mudou a tela, refaz a captura na mesma
   entrega.

## Capturas previstas

Cada linha passa a existir quando a capacidade correspondente estiver executável. Os
identificadores são os do [checklist](../../PROJECT_CHECKLIST.md).

| Captura | Depende de |
|---|---|
| Dashboard da aplicação | `WEB-05` |
| Quadro e lista de tarefas de um projeto | `WEB-07`, segunda parte |
| Planos, consumo e limites | `WEB-08` |
| Checkout e acompanhamento do pagamento | `WEB-09`, `PAY-11` |
| Dashboards do Grafana | `OBS-04` |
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
| `web-entry-page.light.png` | Landing page (`/`) em 1440 px, primeira tela: cabeçalho, aviso "Em construção" com o que já funciona depois da primeira parte do `WEB-07`, apresentação e a ilustração rotulada do projeto | `f81d81d` | Ambiente do Compose recriado com volume novo (`docker compose down --volumes`), imagem construída com o jar e o build da interface desse commit e `docker compose up --detach --no-build --wait`; `page.goto('/')` e captura da área visível, viewport de 1440 × 900. Refeita na entrega do `WEB-07`: o aviso, a legenda da figura do projeto e os textos sobre o que falta mudaram | 2026-12-28 |
| `web-entry-page-mobile.light.png` | A mesma primeira tela em 390 px de largura | `f81d81d` | Idem, com viewport de 390 × 844. Refeita na entrega do `WEB-07`: o aviso e a legenda da figura do projeto mudaram | 2026-12-28 |
| `web-landing-page-full.light.png` | A landing page inteira em 1440 px, do cabeçalho ao rodapé. Alta demais para ser incorporada a um documento: é referenciada por link | `f81d81d` | Idem, viewport de 1440 × 900 e captura da página inteira. Refeita na entrega do `WEB-07`: os textos sobre o que já funciona mudaram | 2026-12-28 |
| `web-landing-collaboration.light.png` | Seção Colaboração da landing page: os três passos, a ilustração rotulada da lista de membros e o que cada papel pode fazer | `0fac7db` | Ambiente do Compose com a imagem desse commit. A seção é recortada da página inteira (captura com `fullPage` e `clip` na região da seção): a captura do elemento desenharia o cabeçalho fixo por cima dela. Refeita na entrega do `WEB-06`: a legenda da figura deixou de dizer que a tela não está disponível. Continua atual: comparada pixel a pixel com a captura da mesma tela feita na jornada do commit `f81d81d`, sem diferença | 2026-12-28 |
| `web-landing-plans.light.png` | Seção Planos da landing page: FREE e PRO lado a lado, o selo "Contratação ainda não disponível" e a nota de que o valor é o da homologação | `9eeddf5` | Ambiente do Compose com a imagem desse commit; seção recortada da captura da página inteira. Continua atual: comparada pixel a pixel com a captura da mesma tela feita na jornada do commit `f81d81d`, sem diferença | 2026-12-27 |
| `web-organization-creation.light.png` | Primeiro acesso: formulário "Crie sua organização" com as boas-vindas, o nome preenchido, o identificador derivado do nome, a ajuda de cada campo e o quadro "O que acontece ao criar" | `0b0ed77` | Ambiente do Compose recriado com volume novo (`docker compose down --volumes`), imagem construída com o jar e o build da interface desse commit e `docker compose up --detach --no-build --wait`. Login no Keycloak com a pessoa sintética `ana.synthetic`, que não participava de nenhuma organização e por isso foi levada de `/home` ao formulário; nome "Agência Lume Digital" digitado; viewport de 1440 × 900. Continua atual: comparada pixel a pixel com a captura da mesma tela feita na jornada do commit `f81d81d`, sem diferença | 2026-12-27 |
| `web-organization-created.light.png` | Página da organização recém-criada: seletor do cabeçalho com o nome dela, navegação da organização (Visão geral, Projetos e Membros), papel Proprietário, dados (nome, identificador e situação Ativa), nota "Em construção" e o aviso "Organização criada" | `f81d81d` | Continuação da jornada: botão "Criar organização". A captura é da página de destino, com o aviso ainda na tela. Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" e a nota mudou | 2026-12-28 |
| `web-organization-switcher.light.png` | Seletor de organização aberto no cabeçalho: as duas organizações da pessoa com o papel em cada uma, a atual marcada, e as entradas "Ver todas as organizações" e "Nova organização" | `f81d81d` | Continuação: a pessoa sintética `bruno.synthetic` criou "Vértice Serviços Empresariais" pelo formulário e convidou a primeira como Gestor, pela tela de membros; depois do aceite, página da Agência Lume Digital com o seletor aberto. Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" e a nota mudou | 2026-12-28 |
| `web-invitation-acceptance-mobile.light.png` | Aceite de convite em 390 px, para quem já tem sessão: com que conta a pessoa entrou, o que acontece ao aceitar, a nota de que o convite vale para o e-mail que o recebeu e só uma vez, e os botões "Aceitar convite" e "Agora não" | `0b0ed77` | Continuação: link do convite aberto numa página de 390 × 844 do navegador em que `ana.synthetic` tinha sessão. Abrir o link não aceita nada. Continua atual: comparada pixel a pixel com a captura da mesma tela feita na jornada do commit `f81d81d`, sem diferença (nessa jornada o convite foi emitido pela tela de membros) | 2026-12-27 |
| `web-invitation-accepted-mobile.light.png` | Depois do aceite, em 390 px: página da organização que convidou, com a navegação da organização, o papel Gestor e o aviso "Convite aceito" | `f81d81d` | Continuação: botão "Aceitar convite". Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" e a nota mudou | 2026-12-28 |
| `web-organizations-suspended.light.png` | Lista "Suas organizações" com uma organização suspensa: ela continua na lista, com o selo "Suspensa" e a explicação de que os dados estão preservados | `0b0ed77` | Continuação: "Vértice Serviços Empresariais" foi suspensa por um operador de plataforma cadastrado só para a captura, pelo procedimento do [runbook](../../operations/runbooks/organization-suspension.md) (`change_organization_status`, motivo `CUSTOMER_REQUEST`); o operador foi desativado em seguida. Sessão de `ana.synthetic` retomada, viewport de 1440 × 900. Continua atual: comparada pixel a pixel com a captura da mesma tela feita na jornada do commit `f81d81d`, sem diferença | 2026-12-27 |
| `web-organization-suspended.light.png` | Página de uma organização suspensa: nenhum dado dela, o aviso com o que a suspensão significa e quem pode reativar, e a saída "Ver suas organizações" | `0b0ed77` | Idem, no endereço da organização suspensa (a API responde `403 tenant.suspended`). Continua atual: comparada pixel a pixel com a captura da mesma tela feita na jornada do commit `f81d81d`, sem diferença | 2026-12-27 |
| `web-organization-overview-mobile.light.png` | Página de uma organização em 390 px: cabeçalho com o seletor abreviado, a navegação da organização e os cartões em uma coluna | `f81d81d` | Idem, organização ativa, viewport de 390 × 844. Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" e a nota mudou | 2026-12-28 |
| `web-invitation-creation.light.png` | Diálogo "Convidar pessoa" sobre a página de membros: e-mail da pessoa, os cinco papéis com a descrição de cada um, Gestor escolhido, e a nota de que o Nexus não envia e-mail e de que o link vem no passo seguinte, uma única vez | `f81d81d` | Mesma jornada: `bruno.synthetic`, proprietário de "Vértice Serviços Empresariais", abre a página de membros, aciona "Convidar pessoa" e preenche o formulário com o endereço da pessoa sintética `ana.synthetic`; a captura é feita antes do envio, viewport de 1440 × 900. O passo seguinte do diálogo, que mostra o link, não é capturado: o link carrega o token do convite (regra 3). Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" | 2026-12-28 |
| `web-members-and-invitations.light.png` | Página de membros como a proprietária vê: as três pessoas da organização com papel, data de entrada e os botões de cada linha (a própria pessoa marcada com "Você"), o filtro de ativos e removidos, e a lista de convites com um pendente (com a data e a hora em que vence e o botão "Revogar"), um revogado e dois aceitos | `f81d81d` | Mesma jornada: `ana.synthetic`, proprietária da "Agência Lume Digital", convidou pela tela `bruno.synthetic` como Administrador e `carla.synthetic` como Gestor, e cada um aceitou com a sua conta; emitiu mais dois convites, para endereços sintéticos que não pertencem a ninguém (`example.test`), e revogou um deles pela tela. Página recarregada, para não haver aviso na tela, e captura da página inteira, viewport de 1440 × 900. Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" | 2026-12-28 |
| `web-member-role-change.light.png` | Diálogo "Alterar o papel" de uma pessoa: os cinco papéis com a descrição de cada um, Leitor escolhido, e o quadro "O que mais muda" com a consequência (tarefas abertas em projetos ativos ficam sem responsável) | `f81d81d` | Continuação: botão "Alterar papel" na linha de Carla Synthetic, papel Leitor escolhido; o diálogo foi cancelado depois da captura, e o papel não mudou. Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" | 2026-12-28 |
| `web-members-mobile.light.png` | A página de membros em 390 px: navegação da organização, botão "Convidar pessoa" e a lista de pessoas com o papel e os botões de cada linha abaixo do nome | `f81d81d` | Continuação: a mesma página, na sessão de `ana.synthetic`, viewport de 390 × 844, área visível. Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" | 2026-12-28 |
| `web-members-manager-view.light.png` | A página de membros para quem é Gestor: a lista de pessoas com os papéis, sem botões de alteração e sem "Convidar pessoa"; o cartão "Convites" explica quem convida e altera papéis | `f81d81d` | Continuação: a mesma página na sessão de `carla.synthetic`, que é Gestor na organização; viewport de 1440 × 900. Refeita na entrega do `WEB-07`: a navegação da organização ganhou "Projetos" | 2026-12-28 |
| `web-project-creation.light.png` | Diálogo "Novo projeto" sobre a página de projetos: nome e descrição preenchidos, a ajuda de cada campo, e os avisos dos três projetos criados logo antes | `f81d81d` | Mesma jornada: `ana.synthetic`, proprietária da "Agência Lume Digital", criou pela tela "Site institucional 2026", "Integração com o ERP" e "Campanha de lançamento", e a captura é feita com o formulário do quarto projeto preenchido, antes do envio; viewport de 1440 × 900 | 2026-12-28 |
| `web-projects-and-plan-usage.light.png` | Página de projetos como a proprietária vê: quatro projetos com a situação de cada um (três ativos e um arquivado) e o uso do plano FREE, 3 de 5 projetos ativos, em texto e no medidor | `f81d81d` | Continuação: "Site institucional 2026" foi arquivado na página dele, e a lista foi aberta de novo. A jornada para se o uso do plano não for exatamente "3 de 5 projetos ativos" | 2026-12-28 |
| `web-project-participants-addition.light.png` | Diálogo "Adicionar participantes": a confirmação da pessoa que acabou de entrar, quem já participa e quem ainda pode ser adicionado | `f81d81d` | Continuação: página de "Portal do cliente", botão "Adicionar participantes" e "Adicionar" na linha de Bruno Synthetic; a captura é feita depois da resposta da API | 2026-12-28 |
| `web-project-details.light.png` | Página de um projeto como a proprietária vê: situação, data, descrição, os três participantes, os botões de alteração e a nota de que a tela de tarefas ainda está sendo construída | `f81d81d` | Continuação: Carla Synthetic também adicionada, e a página aberta de novo | 2026-12-28 |
| `web-project-version-conflict.light.png` | Conflito de edição entre duas pessoas: o salvamento recusado, o que foi digitado mantido no campo, o nome atual mostrado no mesmo diálogo e a escolha entre salvar de novo e usar a versão atual | `f81d81d` | Continuação: com o diálogo de edição de `ana.synthetic` aberto e o nome já digitado, `carla.synthetic`, com o papel Gestor e participante do projeto, salvou outro nome na sessão dela. O salvamento de `ana.synthetic` recebeu `412` da API. Nada é simulado; o diálogo foi cancelado depois da captura | 2026-12-28 |
| `web-project-archived-mobile.light.png` | Projeto arquivado em 390 px: a nota de que ele fica só para consulta e não conta no limite, e nenhum botão de alteração, mesmo para a proprietária | `f81d81d` | Continuação: página de "Site institucional 2026", viewport de 390 × 844, área visível | 2026-12-28 |
| `web-projects-mobile.light.png` | Página de projetos em 390 px com o plano no limite: 5 de 5 projetos ativos, o que libera uma vaga e o que o PRO permite, texto que só o proprietário lê | `f81d81d` | Continuação: mais dois projetos criados pela tela; viewport de 390 × 844, área visível | 2026-12-28 |
| `web-project-creation-plan-limit.light.png` | Criação recusada pelo limite do plano: a API recusa o sexto projeto ativo, e o diálogo diz que nada foi criado e o que libera uma vaga, sem perder o que foi digitado | `f81d81d` | Continuação: com cinco projetos ativos, envio de um sexto, "Central de relatórios", que recebeu `409 entitlements.quota_exceeded`; viewport de 1440 × 900 | 2026-12-28 |
| `web-design-system-tokens.light.png` | Referência do Design System: marca, cores e tipografia | `2dc6087` | Servidor de desenvolvimento (`npm run dev`), `styleguide.html`, captura da seção de fundamentos | 2026-12-27 |
| `web-design-system-components.light.png` | Referência do Design System: botões, formulários, badges, avatares, alertas e tabela | `2dc6087` | Servidor de desenvolvimento, `styleguide.html`, captura das seções de componentes. Os nomes e tarefas mostrados são fictícios e existem só nessa página | 2026-12-27 |
| `web-form-unknown-outcome.light.png` | Formulário depois de uma alteração que terminou sem confirmação: a mensagem manda conferir antes de repetir e o conteúdo digitado continua no campo | `30b224d` | Servidor de desenvolvimento, `styleguide.html`, seção do formulário com envio, em 1440 px. A resposta é simulada pela própria página ("Sem resposta: resultado desconhecido"); nenhum servidor foi chamado | 2026-12-27 |
| `web-session-ended.light.png` | Aviso de sessão encerrada como diálogo, com a entrada em outra aba e a ida para a página de entrada | `30b224d` | Servidor de desenvolvimento, `styleguide.html`, botão "Simular sessão encerrada", viewport de 1440 × 900. A perda de sessão é simulada pela página | 2026-12-27 |
| `web-session-ended-inside-dialog-mobile.light.png` | O mesmo aviso desenhado dentro de um diálogo da página que já estava aberto, entre o título e o corpo, com o campo ainda preenchido | `30b224d` | Idem, com o diálogo "Novo projeto" aberto e viewport de 390 × 844. O nome digitado é fictício | 2026-12-27 |

A interface tem só o tema claro; por isso não há variante `.dark` dessas capturas (regra 5).

As capturas das telas do produto saíram de uma única jornada automatizada (Playwright), sobre um
banco vazio e com as pessoas sintéticas do realm local. A jornada para em qualquer erro de página
e em qualquer erro de console que não seja uma das recusas que ela provoca de propósito, escritas no
console pelo próprio navegador: o `403` da organização suspensa, o `412` da edição concorrente e o
`409` do projeto que excede o plano. O nome que aparece no cabeçalho
("Ana Synthetic") é o dessa pessoa sintética, e os demais nomes e endereços de e-mail são das pessoas
sintéticas do realm local ou endereços inventados sob `example.test`, domínio reservado para
exemplos. Todo convite da jornada é emitido pela tela de membros, e o link é lido do diálogo que o
mostra uma única vez: esse diálogo nunca é capturado, os links ficam só na memória do processo que
conduz a jornada e o token fica no fragmento do endereço, que a captura do aceite não mostra. Os
convites aceitos não valem mais; o que ficou pendente existe só no banco local e descartável da
captura, e o link dele não foi guardado.
