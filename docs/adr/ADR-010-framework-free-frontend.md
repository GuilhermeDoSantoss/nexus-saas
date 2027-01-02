# ADR-010 — Frontend HTML/CSS/JavaScript sem framework

- **Status:** Aceito em 2026-12-27 pelo responsável. Fundação implementada no `WEB-01` e cliente
  HTTP no `WEB-02`, com dois refinamentos registrados na seção "Implementação". A política do
  checkout (item 8) está implementada para o Pix e o cartão de crédito (`WEB-09`). A do débito com
  3DS está em observação (`PAY-09`), e a definitiva depende de `GOV-22`.
- **Data:** 2026-12-20
- **Capacidades afetadas:** Web Frontend, Payment Processing (checkout)
- **Prioridade:** P0

## Contexto

A stack determina HTML5, CSS3, JavaScript moderno com ES Modules, Bootstrap 5.3 e Vite 7, sem
React, Angular, Vue, TypeScript, React Router ou TanStack Query. São 19 telas, com autenticação
conduzida pelo backend (BFF) e exigência de mesmo origin. Resta decidir como estruturar a
aplicação sem um framework.

## Decisão

1. **Aplicação multi-página (MPA).** Cada tela é um documento HTML real, declarado como entrada
   do build do Vite. Não há roteador no cliente.
2. **JavaScript organizado por funcionalidade** em ES Modules:
   `src/features/<feature>/` (página, estado local, chamadas) e `src/shared/`
   (`api`, `components`, `styles`, `utils`).
3. **Componentes como funções** que recebem dados e devolvem nós DOM, construídos com
   `createElement` e `textContent`. `innerHTML` com dado não confiável é proibido.
4. **Um único cliente HTTP** (`shared/api`): `fetch` com `credentials: 'same-origin'`, envio do
   token CSRF em mutações, tradução de Problem Details em erros tipados, tratamento central de
   `401` (redireciona ao login), `403`, `404`, `409`, `412` e `429`.
5. **Estado**: local à página. Sem store global. O tenant atual está na URL, que é a fonte de
   verdade do contexto no navegador; o backend valida sempre.
6. **Bootstrap via npm**, empacotado pelo Vite. Sem CDN.
7. **Mesmo origin.** Em produção, os assets compilados são servidos pela própria aplicação
   (incluídos no artefato pelo build). Em desenvolvimento, o servidor do Vite faz proxy das rotas
   de backend, de modo que o navegador enxerga um único origin.
8. **Content Security Policy** restritiva: `default-src 'self'`, sem script inline, sem `eval`.
   A rota de checkout é a única exceção, com as regras decididas em 2026-12-20 (`GOV-20`):
   - política **dedicada e mínima, aplicada somente à rota de checkout**; todas as outras rotas
     mantêm a política estrita;
   - nenhuma fonte curinga (`*`, nem esquema isolado como `https:`), nenhum `'unsafe-inline'` e
     nenhum `'unsafe-eval'` como solução genérica para integrar o checkout;
   - cada origem do provedor listada explicitamente, por diretiva: `script-src` (SDK),
     `connect-src` (chamadas feitas pelo SDK), `frame-src` (quadros do desafio 3DS) e
     `form-action` (se o fluxo 3DS enviar formulários);
   - a lista de origens usa somente o que a documentação oficial afirma. Hoje ela confirma uma
     origem: `https://assets.pagseguro.com.br`, em `script-src`. As origens de `connect-src`,
     `frame-src` e `form-action` **não estão documentadas**, e a página do 3DS orienta a não
     restringir domínios, o que colide com esta política. O detalhe, as referências e o conflito
     estão na [seção 11 do ADR-007](ADR-007-payment-integration-strategy.md);
   - a política **está implementada para o Pix e o cartão de crédito** (`WEB-09`), já imposta: libera
     em `script-src` só o arquivo da biblioteca, e só quando o provedor em uso precisa dele. As
     origens do débito com 3DS serão observadas em sandbox: onde ele é ligado, a política de
     `/checkout` já vai em modo somente-relatório (`Content-Security-Policy-Report-Only`). Se o
     débito não couber na política, a saída é nova decisão do responsável pelo projeto, nunca um
     afrouxamento silencioso.
9. **Armazenamento**: nenhum token ou dado sensível em `localStorage` ou `sessionStorage`.
10. **Qualidade**: ESLint, Stylelint, html-validate, testes de módulos com Vitest, Playwright em
    viewport desktop e mobile.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| React / Vue / Angular | Ecossistema, componentes, produtividade em UIs complexas | Proibidos pela stack | Fora da stack |
| SPA em JavaScript puro com roteador próprio | Transições sem recarga | Reimplementar roteamento, histórico e foco acessível; mais código próprio para manter | MPA entrega o mesmo valor com menos risco |
| Renderização no servidor (Thymeleaf) + JavaScript pontual | Menos JavaScript | Acopla apresentação ao backend; diverge da stack (Vite, ES Modules, Fetch) | Não atende à stack definida |
| Web Components | Encapsulamento nativo | Shadow DOM complica o uso dos estilos do Bootstrap | Funções que devolvem DOM são suficientes |

## Consequências

- Positivas: poucas dependências de runtime; navegação, histórico e deep links funcionam por
  padrão; superfície de XSS reduzida pela ausência de templates com interpolação de HTML; cada
  página carrega apenas o JavaScript de que precisa.
- Negativas e trade-offs aceitos: recarga completa entre telas; sem reatividade declarativa (a
  atualização de DOM é manual); risco de duplicação entre páginas se a disciplina de componentes
  compartilhados falhar; mais código de infraestrutura próprio (cliente HTTP, formulários,
  toasts) do que em um framework.
- O crescimento do produto pode tornar essa escolha cara. O sinal para revisitar a decisão é a
  necessidade recorrente de estado compartilhado entre telas ou de atualização em tempo real.

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Usar `innerHTML` com dado do backend | XSS armazenado | Regra de lint; teste com payload malicioso em nomes de projeto e tarefa |
| Chamar `fetch` fora do cliente compartilhado | Mutação sem CSRF; erro sem tratamento | Regra de lint que restringe `fetch` a `shared/api` |
| Guardar token em web storage | Exfiltração por XSS | Regra de lint; teste Playwright inspecionando o storage |
| Esconder botão sem checar no backend | Falsa sensação de autorização | Testes de autorização na API, independentes da interface |
| Carregar script de CDN | Quebra da CSP e dependência externa | Teste que valida o header CSP e a ausência de origins externos |
| Aplicar a política do checkout a outras rotas, ou ampliá-la com `*`, esquema isolado, `'unsafe-inline'` ou `'unsafe-eval'` | A exceção do provedor de pagamento vira regra; script de terceiro ou injetado alcança telas com dados do tenant (`GOV-20`) | Teste que lê o header de cada rota: a de checkout só contém as origens aprovadas; as demais não contêm origem externa |

## Implementação (`WEB-01`, 2026-12-27)

Como cada item da decisão foi realizado está em
[interface web](../architecture/WEB_FRONTEND.md). Dois pontos saíram diferentes do texto acima, na
direção da própria decisão, e ficam registrados para conhecimento do responsável:

| Item | Texto da decisão | Como foi implementado | Por quê |
|---|---|---|---|
| 7 | Assets "incluídos no artefato pelo build" | O build da interface entra na **imagem** da aplicação (`/application/web/`), não no jar; a aplicação o encontra por `nexus.web.root` e recusa subir se uma página ou um arquivo referenciado faltar | O jar continua sendo construído sem Node.js e sem rede para o npm, e o gate do backend não passa a depender do frontend. No pipeline, a imagem leva exatamente o `dist/` que o job do frontend aprovou. Mesma origem preservada |
| 8 | `default-src 'self'` | `default-src 'none'`, com `'self'` declarado diretiva a diretiva (`script-src`, `style-src`, `img-src`, `font-src`, `connect-src`), mais `frame-ancestors 'none'`, `base-uri 'none'` e `form-action 'none'` | Mais restritiva: um tipo de recurso que ninguém previu fica negado em vez de liberado para a própria origem. Sem inline e sem `eval`, como decidido |

O item 4 foi implementado na fundação (mesma origem, CSRF nas mutações, Problem Details como erro
tipado) e completado no `WEB-02`: tratamento central de cada status com texto próprio da
interface, limite de tempo, cancelamento, `If-Match`, `Idempotency-Key`, paginação por cursor,
escopo de organização e recuperação de sessão
([interface web](../architecture/WEB_FRONTEND.md), seção 5). As proteções da tabela de invariantes
que já existem: as quatro regras de lint (HTML em string, web storage, `fetch` fora de
`shared/api`, direção dos imports), com teste que prova que reprovam; teste de navegador que
inspeciona o web storage depois do login; teste que compara a política enviada pelo backend com a
do servidor de desenvolvimento e rejeita qualquer origem externa.

## Itens não verificados

- ~~Compatibilidade do Vitest 5 com Vite 7~~: verificada no `WEB-01` (Vitest 5.1.2 com Vite 7.3.8,
  148 testes de módulos executados).
- Política de conteúdo do checkout: está implementada para o Pix e o crédito (item 8), mas a
  biblioteca do PagBank ainda não foi executada sob ela: isso só o sandbox mostra (`EXT-03`). Para o
  débito, a lista de origens não está fechada: as de conexão, de quadros e de formulário do 3DS
  precisam ser observadas em sandbox (ADR-007, seção 11).
- ~~Forma de incluir os assets no artefato~~: resolvida no `WEB-01` pelo estágio `web` da imagem
  (seção "Implementação"). O tempo do build da interface na máquina de 4 GB não foi medido
  (`FND-10`); na sessão remota o `vite build` leva cerca de 1 s.
