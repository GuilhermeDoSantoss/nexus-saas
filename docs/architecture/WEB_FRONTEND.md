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
> and labels its two product pictures as illustrations. `WEB-04` delivered the first product
> screens: the start router, the list of the person's organizations, the creation form, the page
> of one organization and the acceptance of an invitation, with a header that names the
> organization on screen and switches to another. The organization is part of the address, so two
> tabs work on two organizations without interfering. The other screens (members, projects,
> tasks, plans, payments) come in the next deliveries.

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
| `/overview?organization=<id>` | `frontend/overview.html` | Página de uma organização: nome, identificador, situação e o papel da pessoa. Organização suspensa e organização que não é da pessoa têm estado próprio | Idem; quem não participa da organização recebe "não encontrada" |
| `/invitation#token=<token>` | `frontend/invitation.html` | Aceite de um convite recebido por link | Qualquer pessoa abre; só aceita quem entrou com o e-mail convidado e confirmado |
| `/styleguide.html` | `frontend/styleguide.html` | Referência do Design System, com cada componente e seus estados | Só o servidor de desenvolvimento; não entra no build nem na imagem |

Quem entra hoje cria uma organização, alterna entre as de que participa e aceita um convite
recebido por link (seção 3.2). Membros, emissão de convites, projetos, tarefas, planos e auditoria
ainda não têm tela.

<table>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-entry-page.light.png" alt="Primeira tela da landing page do Nexus em 1440 px, servida pela aplicação: cabeçalho com a marca, os links das seções e o botão Entrar; a faixa 'Em construção', que diz que hoje a pessoa entra com a sua conta, cria organizações, alterna entre elas e aceita um convite recebido; título 'Projetos e tarefas da sua empresa em um só lugar'; botões Entrar e Conhecer os recursos; à direita, a ilustração de um projeto com quatro tarefas e o uso do plano, com a legenda 'Ilustração com dados de exemplo. Esta tela ainda não está disponível.'."><br><sub>Landing page: o que o visitante vê ao abrir.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-organization-creation.light.png" alt="Formulário de primeiro acesso em 1440 px, depois do login pelo Keycloak: cabeçalho com a marca, o seletor 'Organizações' e o menu da conta com o nome da pessoa sintética; título 'Crie sua organização' com as boas-vindas; campo 'Nome da organização' preenchido com Agência Lume Digital; campo 'Identificador' com agencia-lume-digital, derivado do nome, e a ajuda de que ele é único na plataforma e não pode ser alterado depois; botão 'Criar organização'; quadro 'O que acontece ao criar': a pessoa passa a ser a proprietária, a organização começa no plano FREE com até 5 projetos ativos, e a criação fica na trilha de auditoria."><br><sub>Primeiro acesso: quem não participa de nenhuma organização chega direto ao formulário.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-organization-switcher.light.png" alt="Página de uma organização em 1440 px com o seletor do cabeçalho aberto: sob 'Suas organizações', Agência Lume Digital com o papel Proprietário e a marca de atual, e Vértice Serviços Empresariais com o papel Gestor; abaixo, 'Ver todas as organizações' e 'Nova organização'. Atrás do menu, a página mostra o papel da pessoa, os dados da organização com a situação Ativa e a nota 'Em construção'."><br><sub>Seletor de organização: trocar é seguir um link, e a organização da tela é sempre a do endereço.</sub></td>
    <td width="50%" valign="top"><img src="../assets/screenshots/web-organization-suspended.light.png" alt="Página de uma organização suspensa em 1440 px: o seletor do cabeçalho mostra Vértice Serviços Empresariais; no lugar dos dados, um aviso com o título 'Vértice Serviços Empresariais está suspensa', a explicação de que os dados estão preservados mas nada pode ser consultado ou alterado até a reativação, e de que só a equipe que opera o Nexus suspende e reativa; abaixo, o botão 'Ver suas organizações'."><br><sub>Organização suspensa: continua visível, com explicação e sem acesso aos dados.</sub></td>
  </tr>
  <tr>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-invitation-acceptance-mobile.light.png" width="260" alt="Aceite de convite em 390 px, para quem já tem sessão: título 'Aceitar convite'; o texto diz com que conta a pessoa entrou e que, ao aceitar, ela passa a participar da organização que enviou o convite, com o papel definido por quem convidou; a nota diz que o convite vale para o e-mail que o recebeu e só pode ser usado uma vez; botões 'Aceitar convite' e 'Agora não'."><br><sub>Convite aberto pelo link, em 390 px: abrir não aceita nada.</sub></td>
    <td width="50%" valign="top" align="center"><img src="../assets/screenshots/web-invitation-accepted-mobile.light.png" width="260" alt="Depois do aceite, em 390 px: página de Vértice Serviços Empresariais com o papel Gestor e a descrição dele, os dados da organização com a situação Ativa e, sobre o fim da página, o aviso 'Convite aceito', que diz que a pessoa agora participa de Vértice Serviços Empresariais como Gestor."><br><sub>Depois do aceite: a pessoa chega à organização que convidou, com o papel recebido.</sub></td>
  </tr>
</table>

Capturas reais do ambiente do Compose (imagem da aplicação e Keycloak), com as pessoas sintéticas
do realm local e as duas organizações fictícias do projeto. A figura que aparece dentro da landing
é uma ilustração da própria página, rotulada como tal (seção 3.1). Origem de cada captura:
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
│   overview.html, invitation.html
├── styleguide.html                referência do Design System (só desenvolvimento)
├── content-security-policy.js     política dos documentos, espelho da que o backend envia
├── src/
│   ├── features/                  uma pasta por tela ou capacidade
│   │   ├── entry/                 landing page: módulo, estilos e, à parte, os das ilustrações
│   │   ├── home/                  início de quem entrou: para onde cada pessoa segue
│   │   ├── organizations/         lista, criação e página de uma organização
│   │   ├── members/               aceite de convite
│   │   └── styleguide/            referência do Design System
│   └── shared/
│       ├── api/                   cliente HTTP, CSRF, Problem Details, mensagens de erro, sessão,
│       │                          organizações, escopo de organização, paginação por cursor,
│       │                          idempotência
│       ├── components/            início comum das páginas internas, cabeçalho com seletor de
│       │                          organização, avatar, botão ocupado, confirmação, estado vazio,
│       │                          estado de erro, formulário, paginação, sessão encerrada,
│       │                          ícone, toast
│       ├── styles/                tokens, tema do Bootstrap, base, layout, componentes, fontes
│       ├── brand/                 símbolo do Nexus (também é o favicon)
│       └── utils/                 construção segura de DOM, cancelamento, página restaurada,
│                                  endereços das páginas, identificadores, papéis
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

Identidade própria, de produto empresarial: clareza e densidade moderada, pouca decoração. Azul
profundo e índigo como cor da marca e da ação principal; violeta e azul mais vivos só como
destaque; superfícies neutras claras; verde, âmbar e vermelho reservados a sucesso, atenção e
erro ou ação destrutiva.

| Elemento | Decisão | Onde |
|---|---|---|
| Tokens | Dois níveis: primitivos (escalas de cor, espaço, tipo) e semânticos (texto, superfície, borda, ação, perigo). Componentes usam só os semânticos | `shared/styles/tokens.css` |
| Cor | Escala índigo de 50 a 950 (ação principal em 600), neutros frios de 0 a 900, pares de status | idem |
| Tipografia | Inter variável, servida pela própria aplicação (licença SIL OFL 1.1, pacote `@fontsource-variable/inter`); nenhuma fonte vem de terceiros | `shared/styles/fonts.css` |
| Escalas | Tipo de 12 a 48 px (texto padrão em 15 px), espaço em múltiplos de 4 px, raios e sombras discretos | `tokens.css` |
| Ícones | Lucide (licença ISC), importados um a um como dados e desenhados em SVG pelo componente `icon`; nenhum emoji como ícone | `shared/components/icon.js` |
| Marca | Símbolo próprio (um N desenhado como a ligação entre dois pontos, com um nó aceso) e logotipo em texto | `shared/brand/nexus-mark.svg` |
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
    <td width="50%"><img src="../assets/screenshots/web-design-system-tokens.light.png" alt="Referência do Design System: a marca nas versões clara e escura, as escalas de cor índigo e neutra com os destaques e as cores de sucesso, atenção e erro, e a escala tipográfica com a fonte Inter."></td>
    <td width="50%"><img src="../assets/screenshots/web-design-system-components.light.png" alt="Referência do Design System: botões em todas as variações e estados, campos de formulário com validação de erro e de sucesso, badges de situação de tarefa, avatares, os quatro tipos de alerta e uma tabela de tarefas com trilha de navegação e paginação."></td>
  </tr>
</table>

O contraste faz parte do contrato: `tests/unit/design-tokens.test.js` lê `tokens.css` e falha
quando um par de texto fica abaixo de 4,5:1 ou uma borda de controle abaixo de 3:1 (WCAG 2.1 AA).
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
de entrada quando o navegador já tem sessão e mostra o aviso de sessão encerrada.

| Bloco | Âncora | O que traz |
|---|---|---|
| Aviso de disponibilidade | — | "Em construção": o que funciona hoje (a entrada com a conta, a criação de organizações, a troca entre elas e o aceite de um convite recebido) e que a emissão de convites e as telas de membros, projetos e tarefas ainda estão sendo construídas |
| Apresentação | — | Título, resumo, "Entrar", "Conhecer os recursos", o limite do FREE e a ilustração de um projeto |
| Recursos | `#features` | Projetos com participantes, tarefas com responsável, prazo e situação, arquivamento e uso do plano aberto à equipe |
| Colaboração | `#collaboration` | Três passos (criação da organização, convite por link, aceite pela pessoa convidada), a ilustração da lista de membros e o que cada um dos cinco papéis pode fazer |
| Segurança | `#security` | Separação por organização no banco, permissões conferidas no servidor, auditoria que a aplicação não edita, senha que não passa pela aplicação |
| Planos | `#plans` | FREE e PRO lado a lado: limite, preço e período. O PRO traz o aviso "Contratação ainda não disponível" e nenhum botão de compra. Abaixo, o que acontece no fim do período e a nota de que o valor é o da homologação e nenhuma cobrança é feita |
| Perguntas | `#faq` | Sete perguntas e respostas. A primeira diz o que já funciona nesta versão |
| Chamada final e rodapé | — | "Entrar", com o que a entrada dá hoje, e os mesmos links das seções |

O cabeçalho fica fixo no topo, para a entrada estar sempre a um clique. Os links das seções
aparecem nele a partir de 992 px; abaixo disso não caberiam ao lado da marca e do botão, e o
rodapé os repete em qualquer largura. Não há menu que dependa de script.

Regras da página, que valem para qualquer texto público do produto:

- **Só afirma o que o backend já impõe.** Cada número e cada regra tem uma fonte no repositório
  (tabela abaixo). O que ainda não existe é dito como tal: as telas, a contratação do PRO, o
  cadastro aberto e desfazer um arquivamento.
- **Diz o que funciona hoje.** As regras descritas já são aplicadas pelo servidor, mas quem entra
  ainda não encontra todas as telas. Por isso o aviso "Em construção" é a primeira coisa do
  conteúdo, os passos da colaboração são descritos, e não escritos como ações que a página
  oferece, e a chamada final promete só o que existe: a entrada e a criação da organização. O
  aviso encurta a cada tela entregue (encurtou com `WEB-04`; faltam `WEB-05` a `WEB-10`) e sai com
  a última; a revisão `WEB-11` confere.
- **Não promete mais do que a aplicação garante.** A senha fica no provedor de identidade, que faz
  parte do produto: a página diz que a aplicação não a recebe, e não que ela não é guardada. A
  auditoria é imutável para a aplicação; quem administra o banco está fora dessa garantia
  ([auditoria](AUDIT.md)), e a página não afirma o contrário. O preço do PRO é o aprovado para
  desenvolvimento e homologação (`GOV-38`), e a página diz isso ao lado dele.
- **Nada inventado.** Nenhum cliente, depoimento, número de usuários, certificação ou resultado
  comercial.
- **Ilustração é rotulada.** As duas figuras do produto são desenhadas com os componentes do
  Design System e dados de exemplo, porque as telas que representam chegam com `WEB-06` e
  `WEB-07`. Cada uma é uma imagem única para tecnologia assistiva (`role="img"` com descrição) e
  traz a legenda "Ilustração com dados de exemplo. Esta tela ainda não está disponível.". A
  descrição diz o que a figura mostra, inclusive a tarefa sem responsável. O CSS delas fica num
  arquivo à parte (`entry-illustrations.css`), que sai junto com a marcação quando houver capturas
  reais.
- **Um número, um só valor.** O limite do FREE e a validade do convite aparecem em mais de um
  lugar (texto, figura e descrição da figura). Um teste confere que todos dizem o mesmo e que
  nenhum outro prazo ou limite escrito em algarismos aparece na página.
- **Papéis em português.** Proprietário (`OWNER`), Administrador (`ADMIN`), Gestor (`MANAGER`),
  Membro (`MEMBER`) e Leitor (`VIEWER`). É o vocabulário das próximas telas.

| Afirmação da página | Fonte |
|---|---|
| FREE com 5 projetos ativos, PRO com 50 | Catálogo de planos (`plan-catalog-and-entitlements.sql`), [planos e limites](ENTITLEMENTS.md) |
| PRO por R$ 49,90, 30 dias, pagamento único, sem renovação automática | Decisão `GOV-38` do [checklist](../PROJECT_CHECKLIST.md), aprovada para desenvolvimento e homologação, sem cobrança real. O preço ainda não está no catálogo: é texto da página até `WEB-08` |
| Fim do PRO devolve a organização ao FREE, com os dados preservados; acima do limite, novos projetos só voltam a ser criados quando o número de ativos fica abaixo dele | [Planos e limites](ENTITLEMENTS.md), [ADR-012](../adr/ADR-012-subscription-expiration-and-reversals.md), `GOV-38` |
| Arquivar libera a vaga e não pode ser desfeito | [Arquivamento de projetos](PROJECT_ARCHIVING.md) |
| Convite por link, mostrado uma vez, válido por 7 dias, sem envio de e-mail, aceito só pelo e-mail convidado e verificado | [Convites](INVITATIONS.md), `Invitation.VALIDITY`. O backend devolve o token uma única vez, na resposta da criação; a apresentação como link é da tela `WEB-06` |
| O que cada papel pode fazer e quem vê quais projetos | [Matriz de permissões](../product/ACCESS_CONTROL_MATRIX.md) |
| Separação aplicada pelo banco em cada consulta | [RLS por organização](TENANT_ROW_LEVEL_SECURITY.md) |
| Auditoria que a aplicação não edita nem apaga, lida por proprietários e administradores | [Auditoria](AUDIT.md): a role da aplicação só insere, e gatilhos recusam alteração, exclusão e esvaziamento |
| A aplicação não recebe a senha; sessão em cookie que o script não lê | [Sessão do navegador](../security/BROWSER_SESSION.md), [ADR-004](../adr/ADR-004-oidc-bff-and-resource-server.md) |
| Sem cadastro aberto | Realm local (`infra/keycloak/realm/nexus-realm.json`, `registrationAllowed: false`) |

### 3.2 Autenticação, onboarding e organizações (`WEB-04`)

As primeiras telas do produto. O login continua sendo o do provedor de identidade (Keycloak),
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
| `/overview?organization=<id>` | Carregando; conteúdo; suspensa; não encontrada; erro | As mesmas e `GET /organizations/{id}` |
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
continua a mesma enquanto o conteúdo é o mesmo. Por isso esta é a única alteração em que um envio
sem resposta é descrito como seguro para repetir ("Envie de novo, sem alterar os dados e sem sair
desta página"): a segunda tentativa recebe a resposta da primeira, em vez de criar outra
organização. Para quem ainda não participa de nenhuma organização o título é "Crie sua organização"
e não existe "Cancelar", porque não há para onde voltar; no primeiro login na plataforma
(`firstAccess`), o texto também dá as boas-vindas. Criada, a pessoa vai para a página da
organização, que confirma com um aviso e tira a marca do endereço, para que uma recarga não o
repita. A marca é só uma dica escrita num endereço, que qualquer pessoa pode digitar: o aviso
afirma apenas o que a resposta do backend sustenta. Quem cria uma organização é proprietário dela,
então a marca de criação na página de quem não é proprietário não confirma nada, e é retirada do
mesmo jeito.

**Página da organização.** Confirma onde a pessoa está e o que pode fazer ali: nome, identificador
e situação da organização, e o papel da pessoa com o que ele permite
([matriz de permissões](../product/ACCESS_CONTROL_MATRIX.md)). A situação é lida da resposta, e
não presumida: uma situação que a página não conhece aparece como "Não informada", nunca como
"Ativa". Os indicadores (projetos, tarefas, uso do plano) entram neste mesmo endereço com
`WEB-05`; nada na página os imita, e uma nota "Em construção" diz quais telas ainda faltam.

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
  | `invitation.already_member` | A pessoa já participa; nada mudou | Sai |
  | `invitation.inviter_not_authorized` | Quem convidou não pode mais conceder o papel | Sai |
  | `organization.membership_already_exists` | A participação foi registrada por outro pedido ao mesmo tempo | Sai |
  | `invitation.recipient_unverified` | O e-mail da conta ainda não foi confirmado no provedor | Fica |
  | `tenant.suspended`, `429`, `503` | Texto compartilhado (seção 5.1) | Fica |

  Quando o botão sai, entra "Ver suas organizações", que recebe o foco se o botão o tinha. Uma
  sessão que termina no momento do aceite é anunciada uma vez, pelo aviso de sessão (seção 5.3),
  e a escolha "Ir para a página de entrada" é seguida.
- Aceito, o navegador vai para a página da organização com `location.replace`: o endereço que
  guarda um token já usado sai do histórico da aba.

A regra do convite (quem pode aceitar, validade, papel) é toda do backend
([convites](INVITATIONS.md)); a forma do token conferida na tela (43 caracteres) só evita um
pedido para um link cortado.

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
| Integridade | A aplicação recusa subir se uma página do catálogo não existe ou se uma página referencia um arquivo de `/assets/` que não está no build | `WebFrontendConfiguration` |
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
mais restrita de sempre (`default-src 'none'`). A página de checkout terá política própria
(`GOV-20`, `WEB-09`); `Permissions-Policy` e `Cross-Origin-Opener-Policy` ficam para `WEB-11`.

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
| `organizations-api.js` | `listMyOrganizations`, `createOrganization` (com a chave de idempotência) e `readOrganization` (pelo escopo). Uma lista fora do contrato é falha, nunca "nenhuma organização" nem uma lista mais curta: a diferença decide se a pessoa é mandada criar uma |
| `shared/utils/app-routes.js` | Os endereços das páginas internas e a organização que um endereço nomeia (`overviewAddress`, `organizationInAddress`) |
| `shared/utils/identifiers.js` | A forma de um identificador de organização (UUID v4), a que o backend aceita; usada pelo escopo, pelos endereços e pela lista |
| `shared/utils/roles.js` | Os cinco papéis em português e o que cada um permite, com as mesmas frases da landing (um teste compara). Código desconhecido vira "Participante", nunca o código cru nem um papel conhecido |
| `shared/utils/cancellation.js` | Só a tarefa mais recente entrega resultado (`createLatestOnly`); união de sinais de cancelamento |

### 5.1 Regras do cliente

| Regra | Como é cumprida | Por quê |
|---|---|---|
| Nada é repetido sozinho | Nenhuma requisição é reenviada pelo cliente, nem leitura. Única exceção: depois de `403 auth.csrf_rejected` a sessão é lida de novo (o que emite o token atual) e a mesma requisição é enviada mais uma vez | A recusa de CSRF acontece num filtro, antes de qualquer controller: a alteração não foi executada, então repetir não a aplica duas vezes. Em qualquer outro caso, só a pessoa sabe se ainda quer a ação |
| Alteração sem veredito | `ApiError.outcomeUnknown` é verdadeiro quando uma alteração termina sem resposta, com falha do servidor ou com sucesso ilegível. A mensagem manda conferir antes de repetir, e nenhum botão "tentar novamente" é oferecido. A exceção é o `503 platform.dependency_unavailable` da própria aplicação: é um veredito, e a pessoa pode repetir | Uma recusa (`4xx`) é um veredito: nada foi feito. Sem resposta, a alteração pode ter sido gravada. O contrato define o `503` da aplicação, em toda operação, como "nada foi alterado e o pedido pode ser repetido" (a transação não abriu ou foi desfeita); um `503` escrito por algo na frente da aplicação não traz esse código e continua sem veredito |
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
| `401` | A página inteira reage com o aviso de sessão encerrada (seção 5.3); o formulário que falhou não mostra erro próprio e mantém o conteúdo, e a região que não carregou mostra "Sua sessão terminou" sem se anunciar de novo. Numa página que não observa a sessão, formulário e região se anunciam, porque ninguém mais o faria | Sim, numa região: a sessão volta quando a pessoa entra em outra aba | Não |
| `403` | "Você não tem permissão para isso" (`tenant.suspended`: "Organização suspensa") | Não | Não |
| `404` | "Não encontramos este item", sem distinguir o que não existe do que não é da pessoa, como a API | Não | Não |
| `409` | "A ação não pôde ser concluída", sem presumir a causa; a tela nomeia a causa pelo código | Não | Não |
| `412` | "Alguém alterou este item antes de você" | Não | Não |
| `413` | "Conteúdo grande demais" | Não | Não |
| `422` | "A ação não é permitida neste momento" | Não | Não |
| `428` | "Atualize a página" | Não | Não |
| `429` | "Muitas tentativas em pouco tempo", com a espera que o servidor informou em `Retry-After` | Sim | Não |
| `503` | "Serviço temporariamente indisponível" | Sim, também em alteração, quando a resposta é a da aplicação (`platform.dependency_unavailable`) | Sim |
| Outro `5xx` ou resposta fora do contrato | "Algo deu errado do nosso lado" | Sim, em leitura | Sim |
| Alteração sem veredito | "Não foi possível confirmar a ação", com a orientação de conferir antes de repetir | Não | Sim, quando existe |
| Alteração sem veredito, enviada com chave de idempotência | "Não recebemos a confirmação", com a orientação de enviar de novo sem alterar os dados | Sim: a pessoa envia o formulário de novo | Sim, quando existe |

Uma recusa a `HEAD` não tem corpo, e portanto não tem código: ela é descrita pelo status, com os
textos da tabela (`client.refusal_without_body`), em vez de cair em "resposta fora do contrato".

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
  permite "Anterior" sem que a API tenha esse conceito. Só o movimento mais recente conta. Cursor
  recusado pela API (`400 *.invalid_cursor`) faz a lista voltar à primeira página uma vez, e a
  página informa (`restarted`) para a tela dizer por quê. Página vazia depois de uma remoção vira a
  página anterior.
- **Versões.** A leitura devolve a tag junto do valor; a alteração a envia. Em `412`, a tela
  preserva o que foi digitado e oferece ver a versão atual (`WEB-07`); o cliente nunca reenvia com
  a tag nova por conta própria.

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

Uma alteração que termina sem confirmação é dita como tal, sem botão de tentar de novo
(seção 5.1):

<img src="../assets/screenshots/web-form-unknown-outcome.light.png" width="760" alt="Formulário da página de referência depois de um envio sem resposta: alerta 'Não foi possível confirmar a ação', com o texto 'Não recebemos a confirmação do servidor, então não sabemos se a alteração foi salva. Atualize a página e confira antes de tentar de novo', e o campo 'Nome do projeto' ainda preenchido com 'Atlas'.">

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
| Testes de navegador contra a aplicação real (ambiente do Compose no ar; senha da pessoa sintética em `NEXUS_SYNTHETIC_USER_PASSWORD`). O comando sobe o servidor de desenvolvimento, de onde os módulos do cliente HTTP são exercitados contra a aplicação | `npm run e2e:runtime` |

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
   (`responsive.spec.js`) e aos de teclado (`keyboard.spec.js`).
6. Incluir o endereço na lista `pages` de `scripts/smoke-test.sh`, que confere na imagem empacotada
   que a página é servida, com a política de conteúdo e com todos os arquivos que carrega.
7. Rever os textos da landing que dizem o que já funciona (seção 3.1).

O `Dockerfile` copia os arquivos `*.html` por padrão e não precisa mudar.

## 7. Testes

| Camada | O que prova | Onde | Quantidade |
|---|---|---|---|
| Módulos (Vitest, jsdom) | Cliente HTTP (CSRF, limite de tempo, cancelamento, versões, idempotência, sessão perdida), Problem Details, mensagens de erro, escopo de organização, paginação por cursor, sessão, construção de DOM sem interpretar marcação, componentes (formulário, estado de erro, paginação, sessão encerrada, diálogo de confirmação, avisos), recarga de página restaurada pelo histórico, contraste dos tokens, regras de lint; destino de quem entra, endereços das páginas e organização lida do endereço, identificadores, papéis, identificador derivado do nome, token do convite, cabeçalho com o seletor, API de organizações e o limite do FREE igual na landing e no formulário | `frontend/tests/unit/` | 714 em 26 arquivos |
| Navegador, backend simulado (Playwright, Chromium) | O que cada tela faz com cada resposta, sobre o build (`vite preview` servindo o `dist/` que vai para a imagem) e sob a política de conteúdo de produção: estados, teclado, foco, acessibilidade (axe), console sem erro, larguras de 360 a 1440 px sem rolagem horizontal. A referência do Design System não entra no build e é aberta no servidor de desenvolvimento, onde os quatro componentes que trabalham com a API são operados de verdade | `frontend/tests/e2e/pages/` | 393 executados nos projetos desktop e mobile; 85 pulados no mobile, de propósito (teclado, iteração de larguras e os dois testes do próprio verificador de acessibilidade rodam no desktop) |
| Navegador, aplicação real (Playwright) | A entrega: páginas e arquivos da imagem sob a política que a aplicação envia, login no Keycloak, sessão, cookie `HttpOnly`, nada em web storage, saída nas duas pontas. O contrato de que o cliente depende: token CSRF aceito, `ETag` devolvido, `412` para versão antiga e `428` sem versão, lista real percorrida por cursor, cursor recusado, `404` para organização alheia, sessão perdida anunciada uma vez e retomada por login em outra aba. A jornada de onboarding: organização criada pelo formulário, troca pelo seletor com duas abas em organizações diferentes, convite recusado para a conta errada e ainda válido, aceite pela pessoa convidada depois de entrar em outra aba, sessão perdida fechando as páginas; e as quatro páginas internas devolvendo o visitante sem sessão à entrada | `frontend/tests/e2e/runtime/` | 15 |
| Entrega pelo backend (integração, PostgreSQL real) | Catálogo fechado, cabeçalhos, cache, `304`, compressão, métodos recusados, travessia de diretório, destino do login, sessão não renovada por página | `StaticPageDeliveryIntegrationTest` | 77 |
| Backend, unidade | Configuração obrigatória, entity tag, integridade do build na subida, espelho da política | `bootstrap/web/*Test` | 30 |
| Smoke do ambiente | Páginas, política, cache e todos os arquivos referenciados, na imagem empacotada | `scripts/smoke-test.sh`, seção "Interface" | 16 verificações (as seis páginas do catálogo) |

Resposta simulada prova a tela, não a integração; o projeto `runtime` prova a integração dos
fluxos que cobre. Nenhum substitui o outro. Os testes de navegador contra a aplicação real ainda
não rodam no pipeline: dependem do ambiente do Compose e entram com a suíte ponta a ponta
(`WEB-12`).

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

- Existem a landing e as cinco páginas de quem entrou (seção 1). A página de uma organização
  ainda não tem indicadores (`WEB-05`) nem leva a membros, projetos, tarefas, planos ou auditoria:
  ela diz isso numa nota "Em construção".
- A landing descreve capacidades que o backend já impõe, mas cujas telas ainda não existem na
  interface (membros e emissão de convites, projetos, tarefas, planos e auditoria chegam de
  `WEB-05` a `WEB-10`). Quem entra hoje cria organizações, alterna entre elas e aceita um convite
  recebido, e a página diz isso no aviso "Em construção", nas legendas das figuras, na primeira
  pergunta e na chamada final. Esses quatro textos precisam ser encurtados a cada tela entregue e
  removidos com a última; o texto todo volta a ser conferido contra o produto na revisão `WEB-11`.
- Um convite só pode ser aceito pela interface; emiti-lo ainda exige a API
  (`POST /organizations/{id}/invitations`), até a tela de membros (`WEB-06`). É ela que passa a
  montar o link `/invitation#token=<token>` a partir do token que a API devolve uma única vez.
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
- As duas figuras da landing são ilustrações rotuladas, e não capturas: as telas que representam
  não existem. Devem ser trocadas por capturas reais quando `WEB-06` e `WEB-07` forem entregues.
- O preço e o período do PRO são texto da página (decisão `GOV-38`), porque o catálogo de planos
  ainda não tem preço. Passam a vir do backend com `WEB-08` e `WEB-09`.
- Abaixo de 992 px o cabeçalho da landing não mostra os links das seções; o rodapé os repete.
- O contraste que os testes medem é uma amostragem sobre os estilos computados (seção 3), e os
  testes de navegador rodam só no Chromium. Não foram verificados o modo de alto contraste do
  sistema (`forced-colors`) nem o marcador das perguntas no Safari; ficam para a revisão `WEB-11`.
- Falha no retorno do login responde JSON (`401 auth.login_failed`), e endereço fora do catálogo
  responde JSON (`401`); páginas de erro próprias entram com `WEB-10`.
- A tela de login é a do Keycloak, sem a identidade visual do Nexus.
- Abrir `/home` sem sessão registra no console do navegador o `401` da consulta de sessão antes do
  redirecionamento; é o comportamento esperado do navegador para uma resposta `401`.
- Das peças de `shared/api`, as telas já usam o cliente, a sessão, as organizações, o escopo e a
  idempotência; dos quatro componentes de dados, o formulário, o estado de erro e o aviso de
  sessão. A paginação por cursor, as versões (`ETag` e `If-Match`) e o controle de paginação
  ainda não têm tela de produto: os primeiros consumidores chegam com `WEB-06` e `WEB-07`. Até
  lá, o que os prova são os testes de módulo, a referência do Design System e os cenários contra a
  aplicação real.
- Depois do login em outra aba a pessoa volta à mesma página, mas um login feito na própria aba
  (pelo botão "Ir para a página de entrada") termina em `/home`, que a encaminha para a lista ou
  para a sua organização, e não no endereço em que ela estava: o destino depois do login é fixo
  por segurança. Voltar ao endereço de origem exigiria uma lista fechada de destinos no backend;
  não foi feito nesta entrega, porque nenhuma jornada entregue depende disso (o convite usa a
  outra aba).
- A repetição de uma alteração depois de um `503` da aplicação se apoia na frase do contrato ("nada
  foi alterado"). Uma falha de conexão durante o `COMMIT` também sai como `503`, e nesse caso a
  alteração pode ter sido gravada: risco `R-19` do [checklist](../PROJECT_CHECKLIST.md), com a
  correção proposta no backend.
- O aviso de sessão só enxerga diálogo e painel feitos com `Modal` e `Offcanvas` do Bootstrap,
  porque os acompanha pelos eventos deles. Uma sobreposição feita de outro modo receberia o
  diálogo de sessão por cima; a diretriz de frontend proíbe esse outro modo.
- As mensagens existem só em português do Brasil, e os textos compartilhados são genéricos por
  natureza: cada tela precisa nomear as causas que conhece (limite do plano, projeto arquivado).
- Os cenários do cliente contra a aplicação real que exercitam versões e paginação rodam os
  módulos a partir do servidor de desenvolvimento, e não do pacote: o pacote só passa a conter
  essas peças em uso quando existir tela que as importe. Os cenários de onboarding rodam sobre as
  páginas da imagem.
- Uma página com dados da sessão se recarrega quando o navegador a restaura do histórico (cache de
  voltar e avançar), para não mostrar os dados de uma sessão encerrada. A regra tem teste de
  módulo, mas não foi observada em navegador: no Chromium dos testes a página não é restaurada
  desse cache e a navegação comum já a carrega de novo. Falta conferir em Firefox e Safari
  (`WEB-12`).
- Tema escuro, internacionalização e modo offline não existem.
- Só o Chromium é exercitado nos testes de navegador.
