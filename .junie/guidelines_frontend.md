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
│       ├── api/              cliente HTTP do BFF, CSRF, tratamento de erros
│       ├── components/       navbar, sidebar, card, modal, table, form, toast,
│       │                     spinner, pagination, error, empty-state, org-switcher
│       ├── styles/           tokens, tema, utilitários
│       └── utils/            formatação, datas, dinheiro, DOM seguro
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
  não importa de outra (extrair para `shared`).
- Um módulo = uma responsabilidade (renderização, estado da tela, chamada de API separados).

## 3. Integração com o backend

- Único destino: o BFF em `/app/api/v1`, **same-origin**. Nenhuma chamada do browser para
  `/api/v1`, para o Keycloak (além dos redirecionamentos de login) ou para a API do provedor de
  pagamento com credencial.
- Um único cliente em `shared/api`:

  ```js
  export async function request(path, { method = 'GET', body, headers = {} } = {}) {
    const response = await fetch(`/app/api/v1${path}`, {
      method,
      credentials: 'same-origin',
      headers: {
        Accept: 'application/json',
        ...(body ? { 'Content-Type': 'application/json' } : {}),
        ...(isMutation(method) ? { [CSRF_HEADER]: readCsrfToken() } : {}),
        ...headers,
      },
      body: body ? JSON.stringify(body) : undefined,
    });
    return handle(response);
  }
  ```

- Toda mutação envia o token CSRF no header. O nome do header/cookie é o definido pela
  configuração do backend.
- Erros chegam como Problem Details: o cliente converte em um objeto de erro com `status`,
  `code`, `detail`, `correlationId`; as telas tratam por `code`/`status`, não por texto.
- Tratamento padrão: `401` → fluxo de login; `403` → tela de acesso negado; `404` → não
  encontrado; `409`/`412` → recarregar e informar conflito; `422` → mensagens por campo;
  `429`/`5xx` → mensagem genérica com `correlationId` e opção de tentar novamente.
- `ETag` recebido é guardado junto do recurso e devolvido em `If-Match` nas alterações.
- `Idempotency-Key` (UUID gerado uma vez por intenção do usuário) em criação de organização e
  de pagamento; a mesma chave é reutilizada em retry da mesma intenção.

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
  página de checkout recebe uma política própria e mínima, com as origens do provedor listadas
  uma a uma (`GOV-20`); nenhuma outra página carrega script ou frame de terceiros.
- **Autorização**: esconder botão por role é só UX. Toda ação precisa funcionar corretamente
  quando o backend responde `403`/`404`.
- O `tenantId` exibido e usado nas rotas vem da lista de organizações devolvida pelo backend;
  trocar o valor na URL não concede acesso (o backend nega) e a tela trata a negação.
- Dados de cartão: capturados e protegidos pelo mecanismo oficial do provedor (a validar na
  documentação oficial); nunca enviados em claro ao backend do Nexus, nunca logados no console.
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

## 6. Acessibilidade

- HTML semântico (`header`, `nav`, `main`, `button`, `table`, `label` associado a campo).
- Tudo operável por teclado; foco visível; foco movido para o modal ao abrir e devolvido ao
  fechar.
- `aria-live` para toasts e mensagens de erro; `aria-busy` em regiões carregando.
- Contraste mínimo AA; não comunicar estado apenas por cor.
- Imagens com `alt`; ícones decorativos com `aria-hidden="true"`.

## 7. CSS

- Bootstrap 5.3 como base, importado numa camada de cascata própria (`@layer bootstrap`), de
  modo que o CSS do projeto sempre vence sem `!important`; customização por variáveis CSS
  (tokens em `shared/styles/tokens.css`). Cor, espaçamento, raio, sombra e tipografia saem dos
  tokens: valor solto em componente é defeito de revisão.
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

Três regras da seção 4 são impostas pelo ESLint, e um teste prova que cada uma reprova o código
que deveria reprovar: nenhuma string vira HTML (`innerHTML` e equivalentes), nada é gravado em web
storage, e `fetch` só é chamado dentro de `shared/api`. Desligar uma delas num arquivo exige
justificativa no PR.

- Unitários cobrem `shared/api` (CSRF, erros, `ETag`), utilitários (dinheiro, datas, DOM
  seguro) e a lógica de estado das features.
- Playwright cobre: login, onboarding, troca de organização, membros e convites, projetos e
  tarefas, limite do FREE, checkout (com adapter simulado), acesso negado e erros HTTP.
- Sem espera por tempo fixo; seletores por role/label acessível.
- O build de produção é servido pela aplicação backend (mesmo origin): entra na imagem em
  `/application/web/` e a aplicação o localiza por `nexus.web.root`
  ([interface web](../docs/architecture/WEB_FRONTEND.md), seção 4; ADR-010, seção "Implementação").
- Tela nova só é concluída depois de vista em navegador real, nas larguras de 1440, 1366, 1024,
  768, 390 e 360 px, sem rolagem horizontal, sem erro no console e sem requisição duplicada.

## 9. Documentação no código

Comentários em inglês técnico, acima do módulo, da função ou do bloco (regra geral em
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
- [ ] Tenant atual visível? Negação do backend tratada?
- [ ] Lints, unitários, build e Playwright executados (resultado real registrado)?
