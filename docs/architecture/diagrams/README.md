# Diagramas de arquitetura

> **Summary (EN):** Versioned, rendered architecture diagrams of Nexus SaaS. Each view has one
> Mermaid source in `source/` and four generated images in `rendered/` (light and dark, SVG and
> 2x PNG), produced by `scripts/render-diagrams.sh` with a pinned Mermaid CLI. Delivery status is
> encoded by border style, never by colour alone, and planned work is never drawn as implemented.
> The index below lists the views that exist, the planned ones and what will deliver each.

Estes diagramas descrevem o que **existe no repositório** e deixam visível o que ainda é plano.
A fonte de verdade continua sendo o código: quando um diagrama e o código divergem, o diagrama
está errado e deve ser corrigido na mesma entrega que mudou o código.

Os documentos de [`../C4/`](../C4/README.md), [`../sequence/`](../sequence/README.md) e
[`../data/`](../data/README.md) trazem blocos Mermaid embutidos em Markdown, cujo estado é dito no
texto de cada documento. Esta pasta é diferente: guarda imagens renderizadas e versionadas, com o
estado de implementação marcado em cada elemento.

## 1. Estrutura

| Caminho | Conteúdo |
|---|---|
| `source/NN-nome.mmd` | Fonte editável, uma por visão, independente de tema. Nunca contém cor. |
| `source/theme/light.json`, `dark.json` | Configuração do Mermaid (`theme: base` + `themeVariables`) de cada tema. |
| `source/theme/light.classes.mmd`, `dark.classes.mmd` | `classDef` de cada status e elemento neutro, por tema. |
| `source/theme/shared.css` | Regras estruturais iguais nos dois temas (tamanho de rótulos, traço das setas). |
| `rendered/NN-nome.{light,dark}.{svg,png}` | Imagens geradas. Não editar à mão. |
| `rendered/source-fingerprints.txt` | SHA-256 de cada fonte + tema + receita de renderização, usado pelo `--check`. |

O cabeçalho `%%` de cada fonte lista os arquivos do repositório que sustentam o diagrama.

## 2. Legenda visual

O status de entrega é dado **primeiro pelo estilo da borda** e só depois pela cor, para continuar
legível em escala de cinza e para quem não distingue cores. Cada diagrama traz uma legenda apenas
com os status que usa, e o título da legenda explica o significado das setas daquele diagrama.

| Status | Rótulo na legenda | Borda | Significado |
|---|---|---|---|
| `implemented` | Implementado | contínua, 2 px | Existe no código e é exercitado por teste ou pipeline. |
| `planned` | Planejado (P0) | tracejada | Faz parte do P0 e ainda não funciona: não tem código, ou tem só uma parte dele, que o texto do nó diz qual é. |
| `validation` | Em validação | pontilhada, 2,6 px | Documentação validada; homologação com o provedor pendente. |
| `future` | Futuro (P1/P2) | traço-ponto, texto atenuado | Evolução posterior ao P0. |
| `person` | Pessoa | contínua, cantos arredondados | Papel humano. Não carrega status. |
| `external` | Sistema externo | contínua, barras laterais | Sistema fora do Nexus SaaS. Não carrega status. |

Seta contínua: relação que existe hoje. Seta tracejada: relação prevista (no diagrama 05,
dependência permitida pelas regras de arquitetura e ainda sem código que a use).

### Paleta

| Elemento | Claro (fundo `#ffffff`) | Escuro (fundo `#0d1117`) |
|---|---|---|
| `implemented` | fundo `#ddf4ff`, borda `#0969da`, texto `#0a3069` | fundo `#0c2d6b`, borda `#58a6ff`, texto `#e6edf3` |
| `planned` | fundo `#ffffff`, borda `#57606a`, texto `#1f2328` | fundo `#0d1117`, borda `#9da7b3`, texto `#e6edf3` |
| `validation` | fundo `#fff8c5`, borda `#9a6700`, texto `#4d2d00` | fundo `#3b2300`, borda `#d29922`, texto `#f8e3a1` |
| `future` | fundo `#eaeef2`, borda `#6e7781`, texto `#57606a` | fundo `#21262d`, borda `#6e7681`, texto `#9da7b3` |
| `person` | fundo `#f6f8fa`, borda `#1f2328`, texto `#1f2328` | fundo `#161b22`, borda `#c9d1d9`, texto `#e6edf3` |
| `external` | fundo `#eaeef2`, borda `#424a53`, texto `#1f2328` | fundo `#21262d`, borda `#b1bac4`, texto `#e6edf3` |
| Neutro e fronteiras | borda `#8c959f`, texto `#1f2328` | borda `#6e7681`, texto `#e6edf3` |
| Notas e legenda | texto `#57606a`, borda da legenda `#d0d7de` | texto `#9da7b3`, borda da legenda `#30363d` |
| Setas | `#424a53` | `#9da7b3` |

O contraste de cada par texto/fundo foi calculado pela fórmula da WCAG 2.1: o menor valor é
5,48:1 no tema claro e 6,24:1 no escuro (mínimo AA para texto: 4,5:1). As bordas de status ficam
acima de 3:1 contra o fundo da página.

Tipografia: `Arial, Helvetica, sans-serif`, 15 px nos nós e 13 px em rótulos de seta, notas e
legenda. O texto é texto SVG real (`htmlLabels: false`, sem `foreignObject`), sem fonte embutida.

## 3. Como renderizar

Requisitos: Node.js 22 com npm e um Chrome ou Chromium instalado. Nada é instalado dentro do
repositório.

```bash
scripts/render-diagrams.sh                  # todas as visões, quatro arquivos cada
scripts/render-diagrams.sh 03-c4-container  # só as visões nomeadas
scripts/render-diagrams.sh --check          # falha se rendered/ estiver incompleto ou defasado
```

| Variável | Efeito |
|---|---|
| `NEXUS_DIAGRAMS_CHROMIUM` | Caminho do executável do Chrome/Chromium. Sem ela, o script procura em `PUPPETEER_EXECUTABLE_PATH`, `CHROME_BIN`, no Chromium do Playwright, no `PATH` e nos locais usuais do macOS. |
| `NEXUS_DIAGRAMS_TOOLING_DIR` | Onde o Mermaid CLI é instalado. Padrão: `${XDG_CACHE_HOME:-$HOME/.cache}/nexus-saas/diagram-tooling`. |
| `NEXUS_DIAGRAMS_NO_SANDBOX` | `1` inicia o Chromium com `--no-sandbox`; `0` mantém o sandbox. Padrão: `1` como root ou em CI, `0` nos demais casos. |

Na primeira execução o script instala a ferramenta no diretório de cache, com
`PUPPETEER_SKIP_DOWNLOAD=true` (nenhum navegador é baixado).

### Versões

| Ferramenta | Versão | Observação |
|---|---|---|
| `@mermaid-js/mermaid-cli` | 12.2.0 | Fixada no script. |
| `mermaid` | 12.4.1 | Fixada por `overrides`: o CLI a declara como intervalo. |
| `puppeteer` | 25.19.0 | Fixada por `overrides`, pelo mesmo motivo. |
| Navegador | Chrome for Testing 158.0.8127.88 | O usado para gerar as imagens versionadas; não é fixado pelo script. |

A versão é fixada porque a posição de cada caixa é calculada pelo Mermaid no momento da
renderização: outra versão pode mover elementos ou quebrar rótulos de outra forma, e uma mudança
sem relação viraria diff em todas as imagens. Não há lockfile no repositório (as dependências
transitivas não são travadas), para que o scanner de dependências do pipeline não trate uma
ferramenta de documentação como código da aplicação.

### Como os dois temas saem de uma fonte

A fonte só atribui classes semânticas (`class app implemented`). Para cada tema o script monta
uma cópia temporária da fonte, acrescenta `theme/<tema>.classes.mmd`, passa `theme/<tema>.json`
como configuração e `theme/shared.css` como CSS, e define a cor de fundo explicitamente. Não
existem duas cópias de um diagrama.

### O que o `--check` verifica

Renderiza todas as fontes em um diretório temporário (prova que ainda renderizam com a versão
fixada) e falha quando falta alguma das quatro imagens, quando o fingerprint registrado difere do
calculado (fonte, tema ou receita mudaram depois da última renderização) ou quando existe imagem
sem fonte. A defasagem é decidida por conteúdo, não por data de modificação, porque datas não
sobrevivem a um `git clone`. Os bytes das imagens não são comparados (ver seção 5).

## 4. Como escrever ou alterar um diagrama

1. Ler o código que o diagrama descreve e listar esses arquivos no cabeçalho `%%` da fonte.
2. Usar `flowchart` com `subgraph`; os tipos C4 experimentais do Mermaid não são usados. Fluxos
   de requisição entre participantes (como o login da visão 08) usam `sequenceDiagram`: nele as
   classes de status não se aplicam, as cores vêm de `theme/<tema>.json` e o status é dito nas
   notas e na descrição acessível. Ponto e vírgula separa comandos nessa gramática: não usar `;`
   em textos de um diagrama de sequência.
3. Marcar **todo** nó com uma classe de status ou neutra. O que ainda não funciona é `planned`,
   `validation` ou `future`, nunca `implemented`.
4. Declarar `accTitle` e `accDescr`: viram `<title>` e `<desc>` do SVG.
5. Incluir a legenda (`subgraph legend[...]`) só com os status usados.
6. Renderizar, **abrir as imagens dos dois temas** e só então versionar fonte e imagens juntas.

Convenções que o tema e o script pressupõem:

- Nenhuma cor na fonte. Cor nova é mudança de identidade: vai nos dois `*.classes.mmd`.
- As linhas `class ...` ficam no fim do arquivo, depois de todas as setas.
- Ids de nós da legenda começam com `legend` e ids de notas com `note`: é assim que o CSS os
  reconhece e aplica 13 px.
- Negrito exige rótulo em Markdown (`` ["`**Título**<br/>texto`"] ``); quebra de linha é `<br/>`.
  Em rótulo Markdown, uma linha que começa com `+`, `-`, `#` ou `1.` vira lista e perde a quebra.
- Texto em português; identificadores de código (classes, packages, rotas, roles) em inglês.
- Sem contagem de testes, datas ou outro número que envelheça sem que o código mude.
- Nenhum rótulo cronológico numerado; a regra e a verificação estão em
  [`.junie/guidelines_git.md`](../../../.junie/guidelines_git.md). O prefixo de dois dígitos do
  nome do arquivo é apenas a posição da visão no índice.

Comportamentos do Mermaid 12.4.1 observados ao produzir estas visões (são empíricos e podem mudar
em outra versão):

- `flowchart.nodeSpacing` e `flowchart.rankSpacing` não alteraram o layout padrão, nem pela
  configuração nem por diretiva `%%{init}%%`; por isso não aparecem nos arquivos de tema.
  `padding`, `diagramPadding`, `wrappingWidth` e `look` têm efeito.
- Um `subgraph` com seta de saída e título com mais de cerca de 25 caracteres ganha uma área
  vazia na base. Títulos de fronteira são curtos; a explicação vai para um nó de nota.
- Dentro de um `subgraph` sem setas internas visíveis, cadeias verticais de `~~~` formam uma
  grade; `direction` explícito só funciona com uma única cadeia.

### Como incorporar uma visão em um documento

Use `<picture>` com as duas variantes em SVG, caminho relativo, texto alternativo descritivo e um
link para a imagem no tamanho natural. O GitHub escolhe a variante pelo tema do leitor:

```html
<p align="center">
  <a href="docs/architecture/diagrams/rendered/NN-nome.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="docs/architecture/diagrams/rendered/NN-nome.dark.svg">
      <img src="docs/architecture/diagrams/rendered/NN-nome.light.svg" width="640" alt="O que a visão mostra e o que nela é implementado ou planejado.">
    </picture>
  </a>
</p>
```

- O texto alternativo descreve o conteúdo e o estado dos elementos; não repete o título.
- `width` limita a altura das visões verticais, mas não reduza a imagem a menos de 85% da largura
  natural: o texto dos nós tem 15 px e fica difícil de ler abaixo de 12 px. A coluna de leitura
  do GitHub tem cerca de 940 px; visões mais largas que isso são reduzidas de qualquer forma.
- Os PNG existem para uso fora do GitHub (apresentações, documentos); nas páginas do repositório
  use o SVG.
- O [`README.md`](../../../README.md) da raiz traz só uma seleção; toda visão nova entra no índice
  da seção 6.

## 5. Reprodutibilidade e limites conhecidos

- **Mesma máquina:** duas renderizações completas consecutivas produziram SVG e PNG idênticos
  byte a byte (52 imagens, antes das visões 12 e 35).
- **Máquinas diferentes:** não testado. O Mermaid mede o texto no navegador; fontes ou versões de
  navegador diferentes podem deslocar caixas em alguns pixels. Por isso o `--check` não compara
  bytes.
- **Escala:** o layout depende do fator de escala do navegador. Com o SVG gerado em escala 1 e o
  PNG em escala 2, a mesma fonte produziu dois layouts diferentes (60 px de diferença em
  `31-http-security-chains`). O script usa a mesma escala (2) para os dois formatos.
- **Fonte do leitor:** o GitHub exibe o SVG por `<img>`, então a fonte é resolvida na máquina de
  quem lê. As imagens foram geradas com Liberation Sans, que tem as métricas de Arial e
  Helvetica; nessa condição todo rótulo tem pelo menos 6 px livres de cada lado (12 px ou mais,
  exceto o cilindro `postgres` da visão 28). Em uma simulação com DejaVu Sans, cerca de 12% mais
  larga, dois rótulos passam do próprio contorno (o mesmo cilindro, em 4 px, e a nota sem borda
  da visão 27, em 1 px) e outros cinco ficam com menos de 4 px livres.
- **Largura:** as visões têm de 632 a 1.210 px de largura natural (atributo `width` do SVG,
  medido em 2026-12-21). Catorze ficam abaixo de 970 px; as três mais largas são a 36 (1.210 px),
  a 29 (1.167 px) e a 33 (1.155 px), que o GitHub reduz para caber na coluna de leitura. O link
  "ampliar" de cada imagem abre o SVG no tamanho natural.
- **Exibição no GitHub:** o HTML que o GitHub gera para o `README.md` da raiz (API de README
  renderizado, no branch publicado) preserva `<picture>`, `<source>` e `<details>`. Esse HTML foi
  aberto em Chromium nos esquemas claro e escuro, com as imagens do checkout: todas carregam e a
  variante troca com o tema. A página do GitHub em um navegador de leitor não foi vista.
- Os SVG não contêm `<script>`, `foreignObject`, fonte embutida, URL externa nem caminho local; o
  script recusa uma imagem que contenha qualquer um deles.
- **Peso no repositório:** as imagens pesam mais que todo o texto da pasta, sobretudo os PNG. Ao alterar
  uma visão, renderize só ela (`scripts/render-diagrams.sh NN-nome`): em outra máquina uma
  renderização completa pode mudar os bytes de todas as imagens e acrescentar esse peso ao
  histórico sem nenhuma mudança visível.

## 6. Índice das visões

Status do **diagrama**: `Disponível` (fonte e imagens versionadas) ou `Previsto` (será produzido
junto com a capacidade indicada; os códigos são os de
[`DELIVERY_PLAN.md`](../../DELIVERY_PLAN.md)). `Disponível` não significa que tudo o que a visão
mostra está implementado: cada elemento carrega o próprio status.

| Nº | Visão | Diagrama | Fonte e imagens, ou capacidade que entrega |
|---|---|---|---|
| 01 | Visão geral do produto | `Disponível` | [fonte](source/01-product-overview.mmd) · [claro](rendered/01-product-overview.light.svg) · [escuro](rendered/01-product-overview.dark.svg) |
| 02 | C4 System Context | `Disponível` | [fonte](source/02-c4-system-context.mmd) · [claro](rendered/02-c4-system-context.light.svg) · [escuro](rendered/02-c4-system-context.dark.svg) |
| 03 | C4 Container | `Disponível` | [fonte](source/03-c4-container.mmd) · [claro](rendered/03-c4-container.light.svg) · [escuro](rendered/03-c4-container.dark.svg) |
| 04 | C4 Component | `Disponível` | [fonte](source/04-c4-component.mmd) · [claro](rendered/04-c4-component.light.svg) · [escuro](rendered/04-c4-component.dark.svg) |
| 05 | Arquitetura do monólito modular | `Disponível` | [fonte](source/05-modular-monolith-modules.mmd) · [claro](rendered/05-modular-monolith-modules.light.svg) · [escuro](rendered/05-modular-monolith-modules.dark.svg) |
| 06 | Clean Architecture dentro dos módulos | `Disponível` | [fonte](source/06-clean-architecture-layers.mmd) · [claro](rendered/06-clean-architecture-layers.light.svg) · [escuro](rendered/06-clean-architecture-layers.dark.svg) |
| 07 | Jornada completa do cliente | `Previsto` | Web Frontend (`WEB`) e Product & Customer Delivery Documentation (`DOC`) |
| 08 | Autenticação com Keycloak, OIDC, PKCE e BFF | `Disponível` | [fonte](source/08-browser-authentication-bff.mmd) · [claro](rendered/08-browser-authentication-bff.light.svg) · [escuro](rendered/08-browser-authentication-bff.dark.svg) |
| 09 | Autenticação M2M e acesso humano | `Disponível` | [fonte](source/09-machine-to-machine-authentication.mmd) · [claro](rendered/09-machine-to-machine-authentication.light.svg) · [escuro](rendered/09-machine-to-machine-authentication.dark.svg) |
| 10 | Provisionamento de uma organização | `Disponível` | Desenhado na [visão 39](rendered/39-organization-onboarding.light.svg) (`ORG-02`); sem diagrama separado, para não haver duas fontes do mesmo fluxo |
| 11 | Resolução do tenant | `Disponível` | Desenhada na [visão 36](rendered/36-restricted-membership-lookup.light.svg) (`ISO-06`), com o contexto por transação na visão 34 |
| 12 | Isolamento das organizações A e B com PostgreSQL RLS | `Disponível` | [fonte](source/12-tenant-isolation-row-level-security.mmd) · [claro](rendered/12-tenant-isolation-row-level-security.light.svg) · [escuro](rendered/12-tenant-isolation-row-level-security.dark.svg) |
| 13 | RBAC e autorização contextual | `Disponível` | A matriz papel × ação está na [visão 36](rendered/36-restricted-membership-lookup.light.svg) e, célula a célula, em [autorização por papel](../AUTHORIZATION.md#2-matriz-implementada) (`ACC-01`, `GOV-25`); a administração de membros está na [visão 40](rendered/40-member-administration.light.svg) (`ACC-02`); convites na [visão 42](rendered/42-invitation-lifecycle.light.svg) (`ACC-03`, `ACC-04`) |
| 14 | Convite e aceite de membros | `Disponível` | Desenhado na [visão 42](rendered/42-invitation-lifecycle.light.svg) (`ACC-03`, `ACC-04`); sem diagrama separado |
| 15 | Gestão de projetos e tarefas | `Disponível` | Desenhada nas visões 45 a 48 (projetos, `PRJ`) e 49 a 51 (tarefas, `TSK`), listadas abaixo; sem diagrama separado |
| 16 | Controle transacional de quotas | `Disponível` | Desenhado na [visão 45](rendered/45-project-creation-with-quota.light.svg) (reserva da vaga, `ENT-02`) e na [visão 47](rendered/47-project-lifecycle-and-quota.light.svg) (devolução, `PRJ-04`); sem diagrama separado |
| 17 | Modelo entidade-relacionamento (tabelas implementadas) | `Disponível` | [fonte](source/17-entity-relationship.mmd) · [claro](rendered/17-entity-relationship.light.svg) · [escuro](rendered/17-entity-relationship.dark.svg) |
| 18 | Contratação FREE para PRO | `Previsto` | Payment Processing (`PAY`) e Plans, Subscriptions & Quotas (`ENT`) |
| 19 | Checkout com Pix, débito e crédito | `Previsto` | Payment Processing (`PAY`) |
| 20 | Comunicação entre Nexus e PagBank | `Previsto` | Payment Processing (`PAY`) |
| 21 | Confirmação financeira e webhooks | `Previsto` | Payment Processing (`PAY`) |
| 22 | Idempotência financeira | `Previsto` | Payment Processing (`PAY`) |
| 23 | Redis e isolamento de cache | `Previsto` | Read Optimization with Redis (`CCH`), P1 |
| 24 | Transactional Outbox e RabbitMQ | `Previsto` | Transactional Outbox & Messaging (`MSG`), P1 |
| 25 | Retry, DLQ e replay | `Previsto` | Transactional Outbox & Messaging (`MSG`), P1 |
| 26 | Observabilidade | `Previsto` | Observability & Operations (`OBS`) |
| 27 | Pipeline de CI/CD e DevSecOps | `Disponível` | [fonte](source/27-ci-cd-pipeline.mmd) · [claro](rendered/27-ci-cd-pipeline.light.svg) · [escuro](rendered/27-ci-cd-pipeline.dark.svg) |
| 28 | Topologia de deployment | `Disponível` | [fonte](source/28-deployment-topology.mmd) · [claro](rendered/28-deployment-topology.light.svg) · [escuro](rendered/28-deployment-topology.dark.svg) |
| 29 | Estratégia e pirâmide de testes | `Disponível` | [fonte](source/29-test-strategy.mmd) · [claro](rendered/29-test-strategy.light.svg) · [escuro](rendered/29-test-strategy.dark.svg) |
| 30 | Backup e recuperação do banco | `Disponível` | [fonte](source/30-database-recovery.mmd) · [claro](rendered/30-database-recovery.light.svg) · [escuro](rendered/30-database-recovery.dark.svg) |

Visões adicionais, fora da lista original, que documentam o que já está implementado:

| Nº | Visão | Diagrama | Fonte e imagens |
|---|---|---|---|
| 31 | Cadeias de segurança HTTP | `Disponível` | [fonte](source/31-http-security-chains.mmd) · [claro](rendered/31-http-security-chains.light.svg) · [escuro](rendered/31-http-security-chains.dark.svg) |
| 32 | Roles e privilégios do banco de dados | `Disponível` | [fonte](source/32-database-roles-and-privileges.mmd) · [claro](rendered/32-database-roles-and-privileges.light.svg) · [escuro](rendered/32-database-roles-and-privileges.dark.svg) |
| 33 | Contrato de erros HTTP (RFC 9457) | `Disponível` | [fonte](source/33-http-error-contract.mmd) · [claro](rendered/33-http-error-contract.light.svg) · [escuro](rendered/33-http-error-contract.dark.svg) |
| 34 | Contexto de tenant por transação | `Disponível` | [fonte](source/34-tenant-transaction-context.mmd) · [claro](rendered/34-tenant-transaction-context.light.svg) · [escuro](rendered/34-tenant-transaction-context.dark.svg) |
| 35 | Duas empresas, uma plataforma, dados separados (visão simplificada do isolamento) | `Disponível` | [fonte](source/35-shared-platform-separate-data.mmd) · [claro](rendered/35-shared-platform-separate-data.light.svg) · [escuro](rendered/35-shared-platform-separate-data.dark.svg) |
| 36 | Da requisição aos dados isolados da organização (resolução do tenant) | `Disponível` | [fonte](source/36-restricted-membership-lookup.mmd) · [claro](rendered/36-restricted-membership-lookup.light.svg) · [escuro](rendered/36-restricted-membership-lookup.dark.svg) |
| 37 | Uma pessoa, várias organizações: identidade global, um papel em cada, listagem e escolha por requisição | `Disponível` | [fonte](source/37-global-identity.mmd) · [claro](rendered/37-global-identity.light.svg) · [escuro](rendered/37-global-identity.dark.svg) |
| 38 | Organização, identidade, membership, permissão e plano | `Disponível` | [fonte](source/38-organization-concepts.mmd) · [claro](rendered/38-organization-concepts.light.svg) · [escuro](rendered/38-organization-concepts.dark.svg) |
| 39 | Onboarding: do login à organização criada | `Disponível` | [fonte](source/39-organization-onboarding.mmd) · [claro](rendered/39-organization-onboarding.light.svg) · [escuro](rendered/39-organization-onboarding.dark.svg) |
| 40 | Administração de membros e a proteção do último OWNER | `Disponível` | [fonte](source/40-member-administration.mmd) · [claro](rendered/40-member-administration.light.svg) · [escuro](rendered/40-member-administration.dark.svg) |
| 41 | Ciclo de vida da sessão do navegador: login, inatividade, limite absoluto, logout e revogação | `Disponível` | [fonte](source/41-browser-session-lifecycle.mmd) · [claro](rendered/41-browser-session-lifecycle.light.svg) · [escuro](rendered/41-browser-session-lifecycle.dark.svg) |
| 42 | Ciclo de vida de um convite: criação, pendente, revogado (manual ou por perda de autoridade do emissor), vencido e aceito | `Disponível` | [fonte](source/42-invitation-lifecycle.mmd) · [claro](rendered/42-invitation-lifecycle.light.svg) · [escuro](rendered/42-invitation-lifecycle.dark.svg) |
| 43 | Paginação por cursor: autorização a cada página, limite e cursor validados, leitura de uma linha a mais, próxima página | `Disponível` | [fonte](source/43-cursor-pagination.mmd) · [claro](rendered/43-cursor-pagination.light.svg) · [escuro](rendered/43-cursor-pagination.dark.svg) |
| 44 | Concorrência otimista: ETag, If-Match, a versão comparada no UPDATE, 412, 428 e 400 | `Disponível` | [fonte](source/44-optimistic-concurrency.mmd) · [claro](rendered/44-optimistic-concurrency.light.svg) · [escuro](rendered/44-optimistic-concurrency.dark.svg) |
| 45 | Criação de projeto com quota transacional: autorização, reserva com lock, auditoria, commit e rollback, 20 criações para 5 vagas, organizações independentes | `Disponível` | [fonte](source/45-project-creation-with-quota.mmd) · [claro](rendered/45-project-creation-with-quota.light.svg) · [escuro](rendered/45-project-creation-with-quota.dark.svg) |
| 46 | Consulta e alteração de projetos: escopo pela matriz, filtragem na consulta, cursor, ETag e If-Match, conflito entre duas pessoas, empresas isoladas | `Disponível` | [fonte](source/46-project-access-and-update.mmd) · [claro](rendered/46-project-access-and-update.light.svg) · [escuro](rendered/46-project-access-and-update.dark.svg) |
| 47 | Ciclo de vida do projeto e quota: criar, alterar, arquivar, devolver a vaga, projeto arquivado definitivo, o limite do FREE | `Disponível` | [fonte](source/47-project-lifecycle-and-quota.mmd) · [claro](rendered/47-project-lifecycle-and-quota.light.svg) · [escuro](rendered/47-project-lifecycle-and-quota.dark.svg) |
| 48 | Participantes de projeto: atribuir e remover com as travas e a matriz, e a saída da organização apagando todas as atribuições | `Disponível` | [fonte](source/48-project-participants.mmd) · [claro](rendered/48-project-participants.light.svg) · [escuro](rendered/48-project-participants.dark.svg) |
| 49 | Ciclo de vida da tarefa: os cinco estados do GOV-05, as transições permitidas, o MEMBER responsável e a saída do participante | `Disponível` | [fonte](source/49-task-lifecycle.mmd) · [claro](rendered/49-task-lifecycle.light.svg) · [escuro](rendered/49-task-lifecycle.dark.svg) |
| 50 | Criação, listagem e leitura de tarefas: travas, matriz, recusas e paginação | `Disponível` | [fonte](source/50-task-creation-and-reading.mmd) · [claro](rendered/50-task-creation-and-reading.light.svg) · [escuro](rendered/50-task-creation-and-reading.dark.svg) |
| 51 | Alteração de tarefa e regra do VIEWER: permissão por parte, travas, recusas e rebaixamento | `Disponível` | [fonte](source/51-task-change-and-assignment.mmd) · [claro](rendered/51-task-change-and-assignment.light.svg) · [escuro](rendered/51-task-change-and-assignment.dark.svg) |

Cada visão disponível também tem PNG em escala 2x (`rendered/NN-nome.light.png` e `.dark.png`),
para uso fora do GitHub.

### O que cada visão disponível mostra como implementado

| Nº | Implementado | Planejado, em validação ou futuro |
|---|---|---|
| 01 | Fundação executável, com a interface web; organizações e convites, projetos e tarefas, planos e quotas, auditoria; a contratação do PRO por Pix, cartão de crédito e cartão de débito; as garantias de isolamento e de controle de acesso. | Boleto; PagBank em validação, com o débito desligado. |
| 02 | Nexus SaaS com organizações, projetos, tarefas e planos; acesso pelo navegador com login OIDC e PKCE; JWT Bearer em `/api/v1`, só leitura, com Client Credentials e validação por JWKS. | Toda a integração com o PagBank (em validação). |
| 03 | Aplicação Spring Boot com o BFF e a interface web servida por ela, PostgreSQL com roles separadas e RLS, Keycloak (login e validação de JWT), observabilidade em profile opcional. | PagBank em validação; worker, RabbitMQ e Redis futuros. |
| 04 | `NexusApplication`, `bootstrap.security` com as seis cadeias, `bootstrap.web` (páginas da interface), `bootstrap.error`, `bootstrap.observability` com métricas e tracing, configuração de runtime; `shared` com contratos de use case, erros de domínio, contexto de tenant e contrato de autorização; os módulos `organizations`, `access`, `projects`, `entitlements` e `audit`. | `payments` em validação: cria, confirma, reconcilia e lista cobranças com o provedor simulado ou por Pix e cartão no sandbox do PagBank, ainda não homologado. `integrations` futuro. |
| 05 | `bootstrap`, `shared`, os cinco módulos de negócio existentes e as dependências entre eles que o código de fato usa, todas verificadas pelo ArchUnit. | `payments` em validação: cria, confirma, reconcilia e lista cobranças com o provedor simulado ou por Pix e cartão no sandbox do PagBank, ainda não homologado; as dependências permitidas que ainda não têm código (setas tracejadas); `integrations` futuro. |
| 06 | As regras do ArchUnit de cada camada e os subpacotes de `adapter`, `application` e `domain` dos módulos. | Nada. O módulo `integrations` ainda não tem código, e a visão diz isso em nota. |
| 09 | Login humano pelo BFF; Client Credentials no Keycloak com os scopes `projects:read` e `tasks:read`; token mínimo (audiência `nexus-api`, sem papéis nem IP); API de integração com assinatura, expiração, emissor, audiência e scope exato; `403` para o resto; vínculo de cada service principal com uma organização, conferido a cada requisição (`IAM-05`); as leituras de projetos e tarefas, em transação somente leitura (`API-07`). | Nada. Escrita pela API de integração exige nova decisão (`GOV-34`). |
| 12 | Requisição autenticada, Tenant Resolver, autorização do use case, `TenantTransactionRunner`, `set_config` local à transação, JdbcClient, pool `nexus-runtime` com a role `nexus_app`, policy canônica `USING`/`WITH CHECK` e a verificação de catálogo no build; as tabelas de negócio com `tenant_id`; os resultados de acesso próprio, cruzado e sem contexto. | Nada. |
| 17 | Catorze das vinte e duas tabelas migradas: as globais `identities`, `plans` (com preço, moeda e período do PRO) e `provisioning_requests`, a raiz `tenants` e as tenant-scoped `memberships`, `subscriptions`, `usage`, `audit_events`, `projects`, `project_members`, `tasks`, `payments`, `payment_status_changes` e `payment_divergences`, com chaves, unicidades e chaves estrangeiras como migradas. | Nada planejado é desenhado. Ficam de fora, embora existam, `invitations`, `service_principal_links`, `platform_operators` e `organization_status_changes`, descritas em [convites](../INVITATIONS.md), [service principals](../../adr/ADR-016-service-principal-links.md) e [suspensão](../ORGANIZATION_SUSPENSION.md). Também ficam de fora `payment_checks`, `payment_treatments`, `payment_notifications` e `payment_contradictions`, descritas no [modelo relacional](../data/relational-model.md). |
| 27 | Os oito jobs do workflow `CI`, incluído o do frontend, e as duas análises do `CodeQL` (Java e JavaScript), com seus gatilhos. As jornadas com o Keycloak real rodam no job da imagem. | Nada planejado; não há deploy. |
| 28 | Conjunto core do Compose: `app`, `postgres`, `keycloak`, o job `migrate` e o volume `postgres-data`; o profile opcional `observability`. | Profile `integration` e produção futuros (nenhum ambiente provisionado). |
| 29 | No pipeline: regras de arquitetura, guarda da infraestrutura, unitários, integração com PostgreSQL real, contexto de tenant e contrato de erros, isolamento adversarial, concorrência, contrato OpenAPI, navegador sobre o build, smoke HTTP e as jornadas de navegador com o Keycloak real. Por comando: carga e recuperação. | As jornadas com o Keycloak real também em celular (`WEB-12`); sandbox do PagBank em validação. |
| 30 | Backup lógico do banco inteiro com checksum e impressões digitais, destino novo provisionado, restauração com recusas e em uma transação, verificação de catálogo, dados e isolamento como `nexus_app`, aplicação de pé sem reaplicar migrations. | Recuperação para um instante (PITR) com arquivamento de WAL. |
| 31 | As seis `SecurityFilterChain`, incluídas a das páginas da interface e a das notificações do provedor de pagamento, e a resposta de cada tipo de requisição, com o `code` do documento de erro ou, para quem navega fora das APIs, uma página; na API de integração, scope exato por operação declarada e negação por padrão. | Nada. |
| 32 | As oito roles (`nexus_migrator`, `nexus_app`, `nexus_lookup`, `nexus_profile_writer`, `nexus_lifecycle`, `nexus_platform_operator`, `nexus_payment_operations`, `nexus_payment_operator`), revogações de `PUBLIC`, quem conecta com qual role, o que a runtime alcança (tabelas por tenant sob RLS, tabelas globais declaradas, funções restritas). | Privilégios coluna a coluna: estão no [inventário de privilégios](../ISOLATION_ASSURANCE.md) e nos verificadores de catálogo. |
| 33 | As exceções dos use cases, as pontes, o `GlobalProblemHandler`, o `ContainerErrorController`, a `ProblemDetailFactory`, o `ProblemLogger` e a `ProblemRepresentation`, que decide entre o documento JSON e uma página. | As recusas do próprio container antes de a aplicação ser escolhida (`ContainerProblemReportValve`), sempre em JSON. |
| 34 | O use case que recebe o contexto validado, a porta `TenantTransactionRunner`, o adapter `JdbcTenantTransactionRunner`, as violações que condenam a transação e a forma canônica das policies de RLS que leem o parâmetro. | Nada. |
| 35 | A regra no banco que limita cada pedido às linhas da própria empresa, sobre os dados de negócio. | Nada. |
| 36 | A sessão do BFF, a organização pedida na rota, a borda HTTP que lê a pessoa só da sessão, o `TenantAccessResolver` com a consulta às funções de lookup, a matriz de permissões (papel efetivo × ação), as recusas `404`/`403`/`503`, os casos de uso de negócio, que verificam os fatos do recurso e as invariantes, o `TenantTransactionRunner` e as policies de RLS. | Nada. A verificação de catálogo do schema `lookup` está no [lookup restrito](../RESTRICTED_MEMBERSHIP_LOOKUP.md). |
| 37 | O token validado, o login do BFF que registra a identidade, a tabela `identities`, memberships independentes da mesma pessoa sintética (OWNER de A, MANAGER de B, MEMBER de C), uma revogada (D) e uma em organização suspensa (E), a listagem `GET /app/api/v1/organizations` pela função `lookup.organizations_of_principal`, a escolha da organização pela rota a cada requisição, o resolvedor de tenant e a matriz de permissões. | Nada. Existem e não estão desenhados aqui: convites que criam ou reativam memberships (visão 42) e o seletor de organização da interface (`WEB-04`). |
| 38 | A identidade global, a membership (tabela `memberships`, papel e estado), a organização (tabela `tenants` isolada por Row-Level Security sobre `id`), a permissão, o plano e a criação pelo usuário, todos implementados. | Nada. Convites: visão 42; administração de membros: visão 40. |
| 39 | O primeiro fluxo de negócio: login, `POST /app/api/v1/organizations` com CSRF e `Idempotency-Key`, a transação de uma organização nova com identificador gerado no servidor, as cinco escritas em ordem, o replay, o rollback e o acesso seguinte pelo resolvedor. | A retenção das chaves (`GOV-26`), sem decisão. Existem e não estão desenhadas: a interface (`WEB-04`) e a leitura da organização (`ORG-03`). |
| 40 | As rotas de membros com sessão e CSRF, o resolvedor de tenant, a recusa antecipada dos papéis que nunca administram, a transação com o lock ordenado de OWNERs, ator e alvo, a revalidação do ator, a matriz com o papel do alvo lido sob lock, a regra do último OWNER, a escrita, a auditoria tipada, a operação concorrente que espera e é recusada, o rollback e as duas leituras paginadas, a de colaboração com o nome de exibição (`GOV-27`). | Nada. Convites e aceite: visão 42. A API de integração não administra membros. |
| 41 | O login com PKCE, state e nonce e a troca do id da sessão, a sessão ativa e sua renovação, o papel relido a cada requisição, o fim por 30 minutos sem requisição, por 8 horas desde o login ou por logout com CSRF, e o logout no Keycloak pelo navegador. | O encerramento iniciado pelo provedor (back-channel logout), marcado como previsto. |
| 42 | A criação por OWNER ou ADMIN com o ator relido sob lock, a liberação do endereço vencido na mesma transação, o estado pendente com só o hash do token e 168 horas de validade, a revogação, o vencimento registrado por operação, o estado efetivo na listagem e o aceite pela destinatária provada pelo e-mail verificado, com membership e auditoria na mesma transação, a revogação automática quando o emissor perde a autoridade (sem reativação ao recuperar o papel) e o trigger que fixa os estados terminais. | A entrega do token à pessoa, que é manual no P0 (sem e-mail). |
| 43 | A autorização refeita a cada página (membro removido recebe 404), o limite de 1 a 100 com padrão 50, a decodificação estrita do cursor vinculada à lista e ao filtro, a leitura sob RLS de uma linha a mais a partir da posição, sem contagem, e o corte que gera ou omite o `nextCursor`. | O cursor não carrega organização nem permissão. |
| 44 | Duas pessoas lendo a mesma versão (`ETag` com a versão e o papel mostrado no corpo), a permissão antes da precondição, a alteração confirmada pelo `UPDATE` que compara e grava numa só instrução, com auditoria na mesma transação, a segunda recusada com `412` sem gravar nada, a releitura, e os casos `428`, `400`, lista e `403`. | Projetos e tarefas usam o mesmo contrato: visões 46 e 51. |
| 45 | A criação de um projeto do início ao commit: matriz e validação antes do banco, a vaga reservada sob `FOR UPDATE` na linha de `usage` com o plano vigente lido do catálogo, o papel reconferido sob `FOR SHARE`, projeto e atribuição, auditoria, o rollback que desfaz tudo, a disputa de 20 criações por 5 vagas e a independência entre organizações. | Listar, ler, atualizar e arquivar projetos (`PRJ-02` a `PRJ-04`): visões 46 e 47. |
| 46 | A lista e a leitura com o escopo decidido pela matriz e aplicado na própria consulta que pagina, o cursor vinculado à organização, a alteração com o projeto travado, o papel reconferido, as recusas `404`, `403`, `409`, `428` e `412`, a versão movida pelo trigger, o conflito entre duas pessoas e sua recuperação, e o isolamento entre empresas. | Arquivar e administrar participantes (`PRJ-04`, `PRJ-05`): visões 47 e 48. Tarefas: visões 49 a 51. |
| 47 | O projeto de `ACTIVE` a `ARCHIVED`: a criação que reserva a vaga, a alteração que move a versão sem tocar a quota, o arquivamento na ordem de locks do ADR-006 que devolve exatamente uma vaga, o projeto arquivado legível e definitivo, e o limite do FREE liberado pelo arquivamento. | Desarquivar não faz parte do escopo. Administrar participantes (`PRJ-05`): visão 48. Tarefas: visões 49 a 51. |
| 48 | A equipe de um projeto: atribuir e remover travando o projeto e depois as duas associações, a matriz de novo, as recusas de arquivado e de alvo inativo; a saída da organização apagando todas as atribuições pelo contrato em `shared`, e a volta sem projeto antigo. | As tarefas que ficam sem responsável na saída: visão 49. |
| 49 | A máquina de estados aprovada (`GOV-05`, com `BLOCKED → DONE`): reabertura só de `DONE`, `CANCELED` terminal, toda outra mudança recusada pelo domínio; o progresso é o próprio estado; o MEMBER responsável muda só o estado; prazo opcional; quem sai deixa as tarefas sem responsável, com auditoria. | Criar, listar, alterar e atribuir pela API (`TSK-02`, `TSK-03`): visões 50 e 51. |
| 50 | A criação de uma tarefa do pedido ao commit: matriz antes do banco, projeto travado para leitura compartilhada (bloqueia o arquivamento, não outras tarefas), associações de quem cria e do responsável, a matriz de novo, recusas de arquivado e de responsável fora do projeto, nascimento em `TODO`; a lista e a leitura por quem lê o projeto, uma consulta por página com filtros e cursor. | Alterar tarefa, transições e responsável: visão 51. |
| 51 | O PATCH de uma tarefa: a permissão de cada parte (detalhes, responsável, estado) antes do banco e de novo com o papel travado, a ordem projeto → associações → tarefa, as recusas (arquivado, transição, responsável inelegível, `If-Match`) e um evento por tipo de mudança; o rebaixamento a VIEWER desatribuindo as tarefas abertas de projetos ativos na mesma transação. | A suíte de isolamento das tarefas (`TSK-04`) está em [tarefas, seção 10](../TASKS.md#10-regressão-e-isolamento-tsk-04). |
