# Diretrizes de Git, PRs e CI

Regras de nomenclatura, branches, commits, pull requests e gates de pipeline.

## Quando consultar

Antes de criar branch, escrever mensagem de commit, abrir PR, alterar workflow de CI ou dar
nome a qualquer artefato do repositório.

## 1. Regra de nomenclatura (vale para todo o repositório)

O trabalho é organizado por **capacidade de negócio**, funcionalidade, componente arquitetural
e microtarefa descritiva — nunca por ordem cronológica numerada.

**Proibido** rotular qualquer coisa com termos de sequência de planejamento seguidos de número
(as palavras em português e inglês para estágio cronológico de projeto, e variações como
"implementação da ... X" ou "concluído na ... X").

Aplica-se a: README, código-fonte, comentários, packages, classes, métodos, branches, commits,
pull requests, diagramas, documentação, checklists, testes, interface do produto e arquivos de
configuração.

Verificação obrigatória antes de cada entrega — **deve retornar vazio**:

```bash
git grep -n -i -E '\b(fase|phase|etapa|stage)\s*[0-9]+'
```

Para arquivos ainda não rastreados, rodar o equivalente com `rg` ou `grep -rniE` sobre o
diretório de trabalho (excluindo `.git`, `node_modules` e `build`). Ocorrência legítima em
termo técnico de terceiros (ex.: estágio de build de ferramenta) deve ser reescrita para não
casar com o padrão; não se cria exceção na verificação.

`P0`, `P1` e `P2` são usados **exclusivamente** como prioridade de produto, nunca como nome de
branch, escopo de commit ou seção cronológica.

Nomes aceitos (exemplos): Tenant Provisioning, Tenant Isolation, Identity and Access
Management, Project Management, Subscription Management, Payment Processing, Transactional
Outbox, Observability, Customer Onboarding.

## 2. Branches

- Formato: `<tipo>/<capacidade>-<descrição-curta>`, em inglês, kebab-case.
  Exemplos: `feat/tenant-provisioning-idempotency`, `feat/tenant-isolation-rls-policies`,
  `docs/architecture-decision-records`, `fix/access-revoked-membership-check`.
- Uma branch = uma microtarefa de escopo único.
- Branch gerada automaticamente pelo ambiente de execução (nome não descritivo) é aceita como
  veículo de trabalho quando o ambiente não permite outra; o título e a descrição do PR
  carregam o nome descritivo.
- Nunca commitar direto na branch principal.

### 2.1 Branch de integração e destino dos PRs

A branch oficial de integração é `main`, também a branch padrão do GitHub. Ela só recebe mudança por
PR, com os oito checks verdes e a branch atualizada (ruleset `main-protection`, `EXT-06`). As regras
abaixo valem mesmo assim: já houve PR aberto contra a branch errada.

- Todo trabalho novo parte de `origin/main` atualizada (`git fetch origin` antes de criar a
  branch). Exceção: PR empilhado, planejado e declarado como tal, com base e ordem de integração
  na descrição.
- Todo PR declara explicitamente o destino (`base`). Nunca depender da branch padrão, nem do
  botão "Compare & pull request" do GitHub, que propõe a branch padrão.
- Depois de abrir um PR, conferir pela API ou pela página do PR: `base`, `head` e o SHA do
  `head`. Destino errado: fechar sem merge e abrir de novo contra `main`; nunca redirecionar
  integrando a branch errada.
- Nunca abrir PR de sincronização de `main` para uma branch histórica nem o contrário. Um PR assim
  é fechado sem merge, depois de provar que não tem conteúdo exclusivo.
- Um conteúdo, um PR: não abrir um segundo PR para o mesmo `head` ou para o mesmo conjunto de
  commits.
- Depois do merge, conferir que o conteúdo chegou: o commit de merge está em `origin/main` e a
  árvore dele contém as mudanças do PR (por exemplo, `git diff <head do PR> <merge>` limitado aos
  arquivos do PR).
- Conferir o CI e o CodeQL do commit de merge em `main`, não só os do PR.
- Uma entrega só é "integrada" com as duas conferências acima. PR verde não é entrega integrada.

### 2.2 Varredura de segredos antes do push e branches substituídas

O job `Secret scan (Gitleaks)` varre **todas as branches e tags** do repositório, não só o
histórico da branch do PR (`.github/workflows/ci.yml`). Um achado em qualquer branch remota reprova
todo run novo, inclusive o da `main`. Daí duas regras:

- Antes de cada push, rodar o Gitleaks no mesmo modo do CI (`git`, histórico completo, `--redact`)
  sobre a branch que será publicada. Nunca depender só da varredura de diretório. Desde o `INC-02`,
  o hook versionado `scripts/git-hooks/pre-push` faz isso e bloqueia pelo código de saída, junto com
  o gate de nomenclatura e o gate completo; instale com `scripts/install-git-hooks.sh`
  ([gate pré-push](../docs/operations/PRE_PUSH_GATE.md)). Nunca decidir pela leitura da saída de um
  scanner.
- Quando uma branch publicada for substituída por outra (por exemplo, para trocar um valor que o
  scanner reporta), a antiga é retirada do remote assim que o conteúdo estiver preservado na
  substituta, com autorização, depois de comprovar: PR fechado sem merge, nenhum PR dependente,
  nenhum conteúdo exclusivo e o achado classificado (segredo real exige revogação e rotação; excluir
  a branch não apaga o commit do GitHub). Enquanto ela existir, o CI de todo o repositório continua
  vermelho. Exceção em `.gitleaksignore` exige autorização específica.

### 2.3 Antes de criar uma branch (regra permanente)

1. Consultar as branches locais e remotas (`git fetch --prune`, `git branch -a`) e os PRs abertos
   com seus escopos (`gh api 'repos/{owner}/{repo}/pulls?state=open'`).
2. Se já existe branch ativa tratando do mesmo assunto, **continuar nela** e atualizar o PR
   existente. Correção, complemento ou documentação de uma entrega ainda aberta nunca ganha branch
   nem PR próprios.
3. Criar branch nova só quando a entrega anterior estiver integrada ou quando a funcionalidade for
   realmente independente e autorizada.
4. Um PR funcional por vez; sempre partir de `origin/main` atualizada.
5. Preservar o histórico: sem force push, sem excluir branches, sem merge automático.

## 3. Commits — Conventional Commits

```
<type>(<scope>): <imperative summary in English, lowercase, no period>

<body: what changed and why; constraints, invariants and trade-offs>

<footer: BREAKING CHANGE, refs>
```

- `type`: `feat`, `fix`, `refactor`, `perf`, `test`, `docs`, `build`, `ci`, `chore`, `revert`.
- `scope`: módulo ou capacidade — `organizations`, `access`, `projects`, `entitlements`,
  `payments`, `audit`, `integrations`, `shared`, `bootstrap`, `security`, `frontend`,
  `database`, `architecture`, `ci`, `observability`, `product`.
- Resumo com até ~72 caracteres, no imperativo.
- Corpo explica **o porquê**; o diff já mostra o quê.

Exemplos:

```
feat(organizations): implement atomic tenant provisioning
feat(security): enforce tenant isolation with PostgreSQL RLS
feat(projects): enforce project quota atomically
feat(payments): integrate Pix checkout with PagBank
test(payments): validate idempotent payment confirmation
fix(security): reject revoked organization membership
docs(architecture): document tenant isolation strategy
```

Regras:

- Commits atômicos: cada commit compila e mantém os testes verdes.
- Código, teste e documentação da mesma mudança andam juntos.
- Nunca commitar secret, `.env`, credencial, dump de banco com dados, artefato de build ou
  `node_modules`.
- Não reescrever histórico de branch compartilhada; não usar `--no-verify` para contornar gate.

## 4. Antes de finalizar

```bash
git status
git diff
git diff --staged
```

- **Nunca `git add .` ou `git add -A` indiscriminadamente.** Adicionar arquivos por caminho
  explícito, conferindo o que entra.
- Conferir que não há arquivo inesperado, segredo, arquivo temporário ou mudança fora do
  escopo.
- Rodar a verificação de nomenclatura da seção 1.
- Antes de cada commit, a revisão obrigatória de `guidelines_code_review.md`, seção 2.1; antes do
  push, o gate completo (`./gradlew clean check --no-build-cache`) e nova revisão do conjunto.

## 5. Autorizações

| Ação | Regra |
|---|---|
| Commit | Conforme a autorização dada na conversa |
| Push | Conforme a autorização dada na conversa; apenas para a branch de trabalho designada |
| Abrir PR | Somente quando solicitado explicitamente |
| Merge | **Somente com autorização explícita** |
| Tag de release | **Somente com autorização explícita** |
| Force-push em branch compartilhada | Proibido |
| Alterar proteção de branch, secrets ou configurações do repositório | Somente com autorização explícita |

Quando houver conflito entre uma regra do ambiente de execução e uma autorização dada pelo
responsável, declarar o conflito em uma linha e dizer qual foi seguida.

## 6. Pull requests

- Pequenas, com um escopo claramente definido. PR que mistura capacidades é dividida.
- Título no formato Conventional Commits, descritivo e sem rótulo cronológico.
- Seguir o template do repositório quando existir. Descrição mínima:
  - **Contexto e problema**
  - **O que muda** (por módulo/arquivo)
  - **Decisões e trade-offs** (link para ADR quando houver)
  - **Como foi testado** — comandos e resultados reais, separando local e CI
  - **Riscos e limitações**
  - **Checklist**: DoD, guidelines aplicáveis, checklist do projeto atualizado
- PR não é aprovada com gate vermelho. Gate vermelho bloqueia merge.
- Nunca: pular, desabilitar ou colocar teste em quarentena para ficar verde; commit vazio ou
  fechar/reabrir PR para reexecutar CI.

## 7. Gates de CI

### Em pull requests (conforme os componentes existentes)

| Gate | Comando / ferramenta |
|---|---|
| Build, unitários, integração, ArchUnit, formatação | `./gradlew clean check --no-build-cache` |
| Análise estática | CodeQL |
| Secrets | Gitleaks |
| Vulnerabilidades | Trivy (filesystem e imagem) |
| SBOM | CycloneDX |
| Frontend | `npm ci`, lint (HTML, CSS, JS), testes JavaScript, build |
| E2E de navegador | Playwright |
| Contrato | OpenAPI gerado × versionado |
| Nomenclatura | regex da seção 1 |

### Na branch principal

Reexecutar todos os gates e adicionar: build da imagem identificada pelo SHA do commit, smoke
HTTP, E2E, upgrade de migrations, publicação de relatórios e evidências.

### Regras de pipeline

- Actions de terceiros fixadas por SHA de commit; `permissions:` mínimas por job.
- Imagens e ferramentas com versão fixa (sem `latest`).
- Secrets apenas do secret store; nunca ecoados em log; indisponíveis para PRs de fork.
- Suítes que chamam sandbox de provedor ficam em workflow separado, de disparo manual.
- **Nunca declarar pipeline verde sem conferir a execução real** (link ou ID do run).

## 8. Informações de entrega

Ao concluir qualquer implementação ou edição, fornecer: branch utilizada ou sugerida; mensagem
de commit em inglês; descrição detalhada do commit; arquivos alterados; motivo das alterações;
testes executados; resultados reais; riscos e limitações; título sugerido do PR; descrição
sugerida do PR; comandos Git aplicáveis. Formato completo em `guidelines_code_review.md`.

## 9. Checklist rápido

- [ ] Regex de nomenclatura retorna vazio?
- [ ] Branch e commits descritivos, em inglês, no padrão?
- [ ] `git status` e `git diff` inspecionados; arquivos adicionados por caminho?
- [ ] Nenhum secret ou artefato no commit? Gitleaks rodado no modo `git`, como no CI (seção 2.2)?
- [ ] PR pequena, com testes e resultados reais descritos?
- [ ] Commit/push/PR/merge dentro da autorização recebida?
- [ ] Branch criada a partir de `origin/main` atualizada (ou empilhamento declarado)?
- [ ] PR aberto com `base` explícita e conferido (`base`, `head`, SHA) depois de criado?
- [ ] Depois do merge: conteúdo em `main` e CI e CodeQL do commit de merge conferidos?
