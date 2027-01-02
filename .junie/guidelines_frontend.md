# Diretrizes de frontend

Regras para a interface web em HTML5, CSS3 e JavaScript moderno, sem framework de componentes.

## Quando consultar

Antes de criar ou alterar qualquer arquivo em `frontend/` ou teste Playwright.

## 1. Stack

- HTML5, CSS3, JavaScript com ES Modules, Fetch API, Bootstrap 5.3, Vite 7, Node 22 LTS.
- Node 22 LTS. O Blueprint v3.1 exige ≥ 22.12 (mínimo do Vite 7). O piso **22.22.2** é uma
  restrição das ferramentas de lint escolhidas (Stylelint e html-validate), não do blueprint:
  cai se essas ferramentas mudarem. Fixar em `.nvmrc` e em `engines`.
- `package-lock.json` versionado; instalar com `npm ci`. Versões exatas, sem ranges.
- **Proibido**: React, Angular, Vue, TypeScript, React Router, TanStack Query e equivalentes.
  Dependência nova de runtime exige justificativa de uso concreto no PR.

## 2. Estrutura

```
frontend/
├── index.html, *.html        páginas (entradas do Vite)
├── public/                   estáticos copiados sem processamento
├── src/
│   ├── features/             uma pasta por capacidade
│   │   ├── organizations/    onboarding, seletor, configurações
│   │   ├── members/          membros e convites
│   │   ├── projects/         projetos, detalhes, tarefas
│   │   ├── billing/          planos, consumo, checkout, pagamentos
│   │   ├── audit/
│   │   └── dashboard/
│   └── shared/
│       ├── api/              cliente HTTP do BFF, CSRF, erros e mensagens, escopo de
│       │                     organização, paginação por cursor, idempotência
│       ├── components/       navbar, sidebar, card, modal, table, form, toast,
│       │                     spinner, pagination, error, empty-state, org-switcher
│       ├── styles/           tokens, tema, utilitários
│       └── utils/            formatação, datas, dinheiro, DOM seguro, cancelamento
├── tests/                    unitários (Vitest) e e2e (Playwright)
├── package.json, package-lock.json, vite.config.js
```

- A árvore acima é a organização de destino. **Uma pasta de feature nasce junto com a tela que a
  usa**: não criar módulo vazio para prever funcionalidade futura. O que existe hoje, e como
  acrescentar uma página (entrada do Vite, catálogo `StaticPage` do backend, filtro dos alertas e
  testes), está em [`docs/architecture/WEB_FRONTEND.md`](../docs/architecture/WEB_FRONTEND.md).
- Uma página HTML por tela, com um único `<script type="module">` de entrada. Não há roteador de
  cliente.
- Organizar por funcionalidade. Nenhum arquivo "app.js" concentrando tudo.
- `features/*` pode importar de `shared/*`; `shared/*` não importa de `features/*`; uma feature
  não importa de outra (extrair para `shared`); `shared/api` não importa de `shared/components`.
  O lint impõe as três direções.
- Um módulo = uma responsabilidade (renderização, estado da tela, chamada de API separados).

## 3. Integração com o backend

- Único destino: o BFF em `/app/api/v1`, **same-origin**. Nenhuma chamada do browser para
  `/api/v1`, para o Keycloak (além dos redirecionamentos de login) ou para a API do provedor de
  pagamento com credencial.
- Um único cliente em `shared/api`. Uma tela nunca chama `fetch` (o lint recusa) nem monta o
  caminho de uma organização:

  ```js
  import { withQuery } from '../../shared/api/http-client.js';
  import { createOrganizationScope } from '../../shared/api/organization-scope.js';
  import { resourcePath } from '../../shared/api/resource-path.js';
  import { organizationInAddress } from '../../shared/utils/app-routes.js';

  // A organização é a que o endereço da página nomeia (`?organization=<id>`), conferida pela
  // forma. `null` quando o endereço não nomeia nenhuma: a página mostra "não encontrada".
  const tenantId = organizationInAddress();
  const scope = createOrganizationScope(tenantId);

  // Leitura de uma lista: parâmetros por `withQuery`, nunca por concatenação.
  const page = await scope.request(withQuery('/projects', { limit: 25, cursor }), { signal });

  // Recurso com versão: a leitura devolve a tag, a alteração a envia como recebeu. O caminho de
  // um recurso é montado por `resourcePath`, que recusa o que não tem a forma de um identificador.
  const path = resourcePath('/projects', projectId);
  const { value, etag } = await scope.requestVersioned(path);
  await scope.requestVersioned(path, {
    method: 'PATCH',
    body: { name },
    ifMatch: etag,
  });

  // Ao trocar de organização: nada do que estava em curso é entregue depois.
  scope.close();
  ```

- Contrato completo, com o porquê de cada regra:
  [interface web](../docs/architecture/WEB_FRONTEND.md), seção 5. O que uma tela precisa saber:
  - Toda mutação leva o token CSRF; a tela não faz nada para isso.
  - **Nada é repetido sozinho.** A tela nunca reenvia uma alteração por conta própria. Erro com
    `outcomeUnknown` significa que a alteração pode ter sido gravada: a mensagem padrão já manda
    conferir antes de repetir.
  - Erro é sempre `ApiError` (`status`, `code`, `details`, `correlationId`). A tela decide por
    `code` e `status`, nunca por texto, e nunca mostra `detail` nem `details[].message`: o texto
    da pessoa sai de `describeError` e `describeFieldErrors`, com os textos próprios da tela
    passados por código.
  - Cancelamento não é erro: testar com `isCancellation` e simplesmente parar.
  - Busca, filtro e troca de página usam `createLatestOnly` ou o `createCursorPager`, que já o
    aplica: só a resposta mais recente é desenhada.
  - Formulário que altera dados usa `bindForm`; botão solto que dispara requisição usa
    `runWhileBusy`; região que falhou ao carregar usa `errorState`; lista paginada usa
    `createCursorPager` com `paginationControl`, que recebe a lista (`list`, com `tabindex="-1"`)
    para devolver o foco a ela quando o controle some.
  - Toda página interna começa por `openAppPage` (`shared/components/app-page.js`), que lê a
    sessão, manda o visitante à entrada, chama `watchSession`, lê as organizações e desenha o
    cabeçalho, nessa ordem. Uma página não refaz esses passos por conta própria. `watchSession` é
    o que transforma um `401` no aviso de sessão encerrada, em vez de uma mensagem diferente em
    cada tela, e o que tira da tela os dados de quem saiu quando outra pessoa entra no mesmo
    navegador (a identidade é conferida a cada retorno à aba). O aviso é um diálogo, ou um alerta
    dentro do diálogo ou painel aberto ou ainda abrindo; a tela não abre um modal sobre outro.
  - **A organização em tela vive no endereço** (`?organization=<id>`), e em nenhum outro lugar:
    nem variável global, nem web storage, nem cookie. É o que deixa duas abas em duas
    organizações sem interferência. Link para uma página de organização é montado por
    `overviewAddress` (e pelas funções equivalentes das próximas telas), nunca por concatenação.
  - Depois de uma ação que não deve ser repetida ao voltar (aceite de convite, encaminhamento do
    início), a navegação usa `location.replace`. Marca de chegada no endereço (`created=1`) é
    retirada com `history.replaceState` depois de mostrada.
  - Diálogo e painel lateral são sempre `Modal` e `Offcanvas` do Bootstrap, com o conteúdo que a
    tela redesenha dentro de `.modal-body` ou `.offcanvas-body`: é pelos eventos deles que o aviso
    de sessão sabe onde se desenhar, e é fora do corpo que ele fica a salvo de um redesenho.
  - Um diálogo é aberto por `openDialog` ou `confirmAction`, nunca por `new Modal` na tela: são
    eles que tiram o foco de quem abriu (um diálogo por acionamento) e que retêm o Tab enquanto o
    diálogo abre (`holdTabWhileOpening`). O Bootstrap só prende o foco quando a abertura termina;
    sem a retenção, Tab e Enter nesse intervalo acionam um controle da página atrás do diálogo.
  - Alteração pedida por um formulário num diálogo usa `openChangeDialog`; alteração pedida pelo
    botão de um item de lista usa `attempt` (os dois em `shared/components/change-dialog.js`). A
    edição de um recurso com versão usa `openEditDialog` (`shared/components/edit-dialog.js`), que
    já traz o tratamento do `412`; uma tela não escreve o seu. As
    partes de uma página de organização recebem um `createOrganizationPageHost`, e é por ele que
    pedem a releitura da página e relatam uma falha: a recusa que encerra o que a página pode
    mostrar (organização suspensa, recurso que sumiu) é tratada num só lugar.
  - Botão que fica ocupado usa `setButtonBusy` ou `runWhileBusy`, nunca `disabled` direto: o
    navegador tira o foco de um controle desabilitado, e são eles que o devolvem. O botão de um
    item que só será redesenhado depois da releitura fica ocupado até lá (`holdUntilRedrawn`):
    enquanto isso ele ainda oferece uma ação sobre a situação que o recurso já deixou.
  - Um diálogo que começou a fechar não aceita mais nada (`openDialog` o torna inerte e tira o foco
    dele na hora). A animação de saída dura o bastante para um segundo clique ou Enter, e uma
    criação sem chave de idempotência seria feita duas vezes.
- Tratamento padrão por status: `401` → aviso de sessão encerrada (a tela não trata); `403` →
  sem permissão, ou organização suspensa; `404` → não encontrado, sem distinguir do que não é da
  pessoa; `409` → a tela nomeia a causa pelo código; `412` → preservar o que foi digitado, ler e
  mostrar a versão atual (`mergeWithCurrent`, em `shared/utils/version-merge.js`) e nunca reenviar
  sozinha; `428` → recarregar; `400` com `details` → mensagem em cada campo;
  `429` → espera informada pelo servidor; `5xx` → mensagem genérica com código de suporte e opção
  de tentar novamente, só em leitura. Exceção: o `503 platform.dependency_unavailable` da
  aplicação pode ser repetido também em alteração, porque o contrato garante que nada foi
  alterado.
- **Alteração sem resposta não é falha nem sucesso (`R-19`).** Com `ApiError.outcomeUnknown`, a tela
  não diz que algo mudou nem que nada mudou, não envia de novo e mantém o que foi digitado. Lê o estado
  real com prazo (`readRealState`) e conta o que ele mostra: num diálogo, por `findOutcome` de
  `openChangeDialog`; numa edição com versão, `openEditDialog` já faz isso. O texto diz se repetir
  aquela operação é seguro, e por quê; quando não é (criação sem chave de idempotência), a tela procura o
  item antes de a pessoa decidir. "Até agora" acompanha toda leitura que não achou a mudança: o
  pedido ainda pode estar a caminho. A dúvida não é esquecida no passo seguinte: uma recusa, um erro de
  campo ou uma edição desfeita não a apagam; só um sucesso, uma prova pela leitura ou fechar o diálogo.
  A leitura é comparada com o que foi enviado, e não com o que está no formulário, e a tela não
  atribui a mudança a ninguém. Teste a sequência depois da dúvida, e não só a dúvida.
- `ETag` recebido é guardado junto do recurso e devolvido em `If-Match` nas alterações, sem
  edição. Uma edição envia só os campos que a pessoa mudou (`changedFields`): o campo em que ela
  não mexeu nunca sobrescreve o que outra pessoa fez nele.
- Item de lista não traz versão. Uma alteração pedida nele lê o recurso antes, compara com o que
  está na tela o que decide o significado do pedido (a situação da tarefa) e, se já for outro, não
  envia nada e mostra o estado atual. Enviar com a tag recém-lida, sem comparar, aceitaria a versão
  que a pessoa não viu.
- Arrastar e soltar é sempre um extra: a mesma alteração existe em botão, que funciona com teclado,
  toque e leitor de tela.
- Um dia do calendário (prazo) é o texto `AAAA-MM-DD` do contrato, e nunca vira instante: usar as
  funções de `shared/utils/dates.js`. Regra de data é testada em mais de um fuso, porque o pipeline
  roda em UTC.
- `Idempotency-Key` em criação de organização e de pagamento, por `createIdempotentIntent()`: a
  mesma chave enquanto o conteúdo é o mesmo, chave nova quando a pessoa edita, intenção encerrada
  na confirmação. Só um formulário que envia essa chave passa `safeToRepeat` a `bindForm`; é o que
  troca "confira antes de repetir" por "envie de novo, sem alterar os dados".

## 4. Segurança

- **Nenhum token** (JWT, access, refresh, ID) em `localStorage`, `sessionStorage`, cookie
  legível ou variável global. A sessão é um cookie `HttpOnly` que o JavaScript não lê.
- Nenhuma credencial ou chave secreta de provedor no bundle. Variável `VITE_*` é pública:
  nunca colocar secret nela.
- **XSS**: escrever conteúdo com `textContent`, `createElement` e atributos via
  `setAttribute`. `innerHTML`, `insertAdjacentHTML` e `outerHTML` **nunca** recebem dado não
  confiável (resposta de API, URL, formulário). Template estático de marcação é aceitável
  quando não interpola dado do usuário. Sem `eval`, `new Function`, handler inline (`onclick=`)
  ou `javascript:` em URL.
- URLs construídas com `URL`/`URLSearchParams`; parâmetro vindo do usuário nunca define o
  destino de um redirecionamento.
- **CSP** definida pelo backend (`PageResponseHeaders`): `default-src 'none'`, com scripts,
  estilos, fontes, imagens e conexões só do mesmo origin; sem script inline, sem `unsafe-eval`. O
  servidor de desenvolvimento envia a mesma política (`frontend/content-security-policy.js`), e
  um teste do backend falha se as duas divergirem ou se alguma origem externa aparecer. Mudar a
  política é mudar os dois arquivos, com justificativa no PR. O código precisa
  funcionar sob essa política (por isso, sem estilos/handlers inline gerados em runtime). A
  página de checkout recebe uma política própria e mínima (`GOV-20`): libera o arquivo exato da
  biblioteca de cartões, e não o host, e só quando o provedor em uso precisa dela. Nenhuma outra
  página carrega script ou frame de terceiros.
- **Autorização**: esconder botão por role é só UX. Toda ação precisa funcionar corretamente
  quando o backend responde `403`/`404`.
- O `tenantId` usado nas rotas vem do endereço da página, conferido pela forma (UUID v4, uma
  única ocorrência), e os links para uma organização são montados com os identificadores que o
  backend listou. Trocar o valor na URL não concede acesso: o backend nega, e a tela mostra o
  mesmo "não encontrada" para a organização que não existe e para a que não é da pessoa.
- **Segredo que chega por link fica no fragmento** (`#token=`), nunca no caminho nem na query
  string: o fragmento não é enviado ao servidor e não aparece em log, proxy, trace ou `Referer`.
  O valor é lido uma vez, conferido pela forma, enviado só no corpo da requisição que o consome e
  não é guardado em lugar nenhum. Link que abre outra aba a partir de uma página assim leva
  `rel="noopener"`.
- Abrir um link nunca executa uma alteração: a alteração sai de um botão que a pessoa aciona.
- Dados de cartão: cifrados no navegador pelo mecanismo oficial do provedor (ADR-007, seção 9);
  nunca enviados em claro ao backend do Nexus, nunca logados no console.
- Sem `console.log` de dados de negócio em build de produção.

## 5. UX obrigatória

- Estados explícitos em toda tela que carrega dados: **loading**, **vazio**, **erro**,
  **sucesso**.
- **Prevenção de envio duplicado**: desabilitar o botão e marcar `aria-busy` enquanto a
  requisição está em andamento; reabilitar no `finally`.
- Confirmação antes de operação relevante (arquivar projeto, remover membro, revogar convite,
  confirmar pagamento).
- Feedback de toda ação (toast ou mensagem inline), com texto compreensível e sem jargão
  técnico; `correlationId` disponível em erros inesperados.
- **Tenant atual sempre visível** (nome da organização no cabeçalho) e seletor de organização
  acessível em todas as telas internas.
- Responsivo: de 360 px a desktop largo, usando o grid do Bootstrap; tabelas com alternativa
  legível em telas pequenas.
- Dashboard e indicadores exibem **somente dados reais do backend**. Sem número fictício,
  placeholder com aparência de dado real ou gráfico de exemplo.
- Valores monetários formatados com `Intl.NumberFormat('pt-BR', { style: 'currency',
  currency: 'BRL' })` a partir de centavos inteiros; nunca calcular preço no frontend.
- **Texto público só afirma o que o backend já impõe.** Na landing e em qualquer página sem
  sessão, cada número e cada regra tem fonte no repositório, e o que ainda não existe é dito
  como tal. Sem cliente, depoimento, número de usuários, certificação ou resultado comercial
  inventado. Figura que não é captura real do produto é rotulada como ilustração, na legenda
  visível e na descrição para leitor de tela. Um número repetido em mais de um lugar tem teste
  que confere todos ([interface web](../docs/architecture/WEB_FRONTEND.md), seção 3.1).
- **Texto público diz o que funciona hoje.** Regra aplicada pelo servidor não é tela disponível.
  Enquanto uma tela descrita não existir, a página diz isso onde a pessoa lê primeiro, e nenhum
  título ou botão é escrito como ação que a interface ainda não oferece. Cada entrega de tela
  revisa esses textos no mesmo PR.
- **Garantia é escrita com o seu limite.** "A aplicação não recebe a senha" e "a aplicação não
  consegue editar o registro" são verdade; "nenhuma senha é guardada" e "o registro não pode ser
  alterado" prometem mais do que o sistema garante.

## 6. Acessibilidade

- HTML semântico (`header`, `nav`, `main`, `button`, `table`, `label` associado a campo).
- Tudo operável por teclado; foco visível; foco movido para o modal ao abrir e devolvido ao
  fechar.
- Indicador de foco se prova contra o repouso: o teste percorre as paradas do teclado com
  `rememberRestingStyles` e `focusIndicator` (`tests/e2e/support/focus.js`) e exige um contorno ou
  um anel que o controle não tem em repouso. "Tem `box-shadow` em foco" não prova nada em um
  controle que já tem sombra.
- `aria-live` para toasts e mensagens de erro; `aria-busy` em regiões carregando.
- Contraste mínimo AA; não comunicar estado apenas por cor. Os testes de navegador chamam
  `expectAccessible` (`tests/e2e/support/accessibility.js`), e não o axe direto: o axe deixa sem
  decisão o texto sobre gradiente, imagem ou pseudo-elemento e o texto da mesma cor do fundo, e o
  verificador comum mede esses casos, por amostragem ao longo do gradiente, e reprova o que não
  consegue medir (camada translúcida, opacidade reduzida, imagem atrás do texto). Ele analisa a
  página em repouso: espera terminar o que está aparecendo ou sumindo (as etapas intermediárias do
  Bootstrap e toda transição que tem fim) e, se a página não parar, falha dizendo o que ainda se
  move. Um aviso lido no meio do fade-in tem menos contraste do que em repouso, e `toBeVisible` já
  vale com opacidade zero. O teste continua responsável por esperar o que ainda vai ser criado.
- Imagens com `alt`; ícones decorativos com `aria-hidden="true"`.

## 7. CSS

- Bootstrap 5.3 como base, importado numa camada de cascata própria (`@layer bootstrap`), de
  modo que o CSS do projeto sempre vence sem `!important`; customização por variáveis CSS
  (tokens em `shared/styles/tokens.css`). Cor, espaçamento, raio, sombra e tipografia saem dos
  tokens: valor solto em componente é defeito de revisão.
- "Sempre vence" inclui os estados: uma declaração do projeto fora de camada vence também o
  `:hover`, o `:focus-visible` e o `:disabled` do Bootstrap para a mesma propriedade, seja qual
  for a especificidade. Quem define uma propriedade em repouso (`box-shadow`, `outline`,
  `background-color`) define também os estados dela no CSS do projeto; a sombra de repouso dos
  botões apagou o anel de foco do Bootstrap exatamente assim.
- Ícones: Lucide, importados um a um e sempre com alternativa textual ou `aria-hidden`. Emoji não
  é ícone de interface.
- Sem `!important` fora de utilitário justificado; sem estilo inline; sem seletor por ID para
  estilo.
- Classes próprias com prefixo consistente (`nx-`), para não colidir com o Bootstrap.

## 8. Qualidade e testes

| Gate | Ferramenta | Comando (definido no `package.json`) |
|---|---|---|
| Lint JavaScript | ESLint | `npm run lint:js` |
| Lint CSS | Stylelint | `npm run lint:css` |
| Lint HTML | html-validate | `npm run lint:html` |
| Unitários | Vitest | `npm test` |
| Formatação | Prettier | `npm run format:check` (incluído em `npm run lint`) |
| Build | Vite | `npm run build` |
| E2E sobre o build | Playwright (desktop + mobile), com verificação de acessibilidade (axe) | `npm run e2e` |
| E2E contra o ambiente em execução | Playwright com o Keycloak real | `npm run e2e:runtime` |

Quatro regras são impostas pelo ESLint, e um teste prova que cada uma reprova o código que
deveria reprovar: nenhuma string vira HTML (`innerHTML` e equivalentes), nada é gravado em web
storage, `fetch` só é chamado dentro de `shared/api`, e os imports seguem a direção da seção 2.
Desligar uma delas num arquivo exige justificativa no PR.

- Unitários cobrem `shared/api` (CSRF, erros, `ETag`), utilitários (dinheiro, datas, DOM
  seguro) e a lógica de estado das features.
- Playwright cobre: login, onboarding, troca de organização, membros e convites, projetos e
  tarefas, limite do FREE, checkout (com adapter simulado), acesso negado e erros HTTP.
- Sem espera por tempo fixo; seletores por role/label acessível.
- Botão que fecha um diálogo (as respostas de uma pergunta de confirmação e o "Fechar") é
  acionado com `pressToClose` (`tests/e2e/support/dialogs.js`), e não com um clique direto: o
  Bootstrap ignora o pedido de fechar enquanto o diálogo abre, e a abertura começa com o botão
  parado por alguns milissegundos, o que o Playwright toma por pronto. Escape logo depois de abrir
  espera por `waitUntilOpen` ou pelo foco que o diálogo recebe. Botão que envia um formulário não
  precisa disso. A espera é pelo evento de abertura do próprio Bootstrap (`shown.bs.modal`), e não por
  tempo nem por animação: por isso o arquivo de teste que usa esses auxiliares importa `test` e
  `expect` de `tests/e2e/support/test.js`, que registra o evento em toda página.
- O Prettier do projeto ignora espaço em branco no HTML (`htmlWhitespaceSensitivity: "ignore"`).
  Pontuação logo depois de um elemento em linha vai para a linha seguinte e aparece na tela com
  um espaço antes ("e-mail ,"). A pontuação fica dentro do elemento; um teste da landing
  procura espaço antes de pontuação no texto renderizado.
- O build de produção é servido pela aplicação backend (mesmo origin): entra na imagem em
  `/application/web/` e a aplicação o localiza por `nexus.web.root`
  ([interface web](../docs/architecture/WEB_FRONTEND.md), seção 4; ADR-010, seção "Implementação").
- Tela nova só é concluída depois de vista em navegador real, nas larguras de 1440, 1366, 1024,
  768, 390 e 360 px, sem rolagem horizontal, sem erro no console e sem requisição duplicada.

## 9. Documentação no código

Comentários em português brasileiro, acima do módulo, da função ou do bloco (regra geral em
`guidelines_java.md`, seção 8, aplicada ao JavaScript com JSDoc).

- **Módulo de feature e componente de interface**: bloco JSDoc no topo dizendo a
  responsabilidade, de quais endpoints do BFF depende, quais estados renderiza (loading, vazio,
  erro, sucesso) e o que **não** decide (autorização e quota são do backend).
- **`shared/api`**: por que o CSRF é enviado, quando `If-Match` e `Idempotency-Key` são
  obrigatórios, como um Problem Details é convertido em erro de interface e por que nenhum
  token é lido ou armazenado no navegador.
- **Manipulação de DOM**: comentário quando um valor não confiável é inserido, indicando a API
  segura usada (`textContent`, criação de nó) e o motivo.
- **Checkout**: o que é enviado ao SDK do provedor, o que nunca passa pelo backend do Nexus e
  qual origem a CSP precisa permitir para aquele passo.
- **CSS**: comentário apenas para decisão não evidente (ordem de cascata, exceção de contraste,
  ponto de quebra).
- `@param`, `@returns` e `@throws` em funções exportadas; tipos em JSDoc substituem o
  TypeScript, que é proibido pela stack.
- Proibido: comentário que repete o código, diário de desenvolvimento, código comentado.

## 10. Checklist rápido

- [ ] Nenhum framework/biblioteca proibida ou dependência sem uso?
- [ ] Módulos, componentes e `shared/api` documentados conforme a seção 9?
- [ ] Toda chamada passa por `shared/api` para `/app/api/v1`?
- [ ] Mutação com CSRF; alteração com `If-Match`; criação crítica com `Idempotency-Key`?
- [ ] Nenhum dado não confiável em `innerHTML`? Nada em web storage?
- [ ] Loading, vazio, erro e sucesso tratados? Botão protegido contra duplo clique?
- [ ] Resposta atrasada não sobrescreve a atual (`createLatestOnly`, escopo fechado ao trocar de
      organização)? Nenhuma alteração repetida sem a pessoa pedir?
- [ ] Mensagem escrita pela interface, por código, sem texto do servidor na tela?
- [ ] Tenant atual visível? Negação do backend tratada?
- [ ] Lints, unitários, build e Playwright executados (resultado real registrado)?
