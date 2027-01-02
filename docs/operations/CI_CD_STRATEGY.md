# Estratégia de CI/CD

> **Summary (EN):** Progressive GitHub Actions pipelines. Pull requests and the main branch run the
> same gates: backend, interface, scanners, and the container image, which is built, scanned, started
> with PostgreSQL and Keycloak, smoke tested and driven by the browser journeys. The `CI` and
> `CodeQL` workflows exist and run on every pull request and on `main`; the
> `main-protection` ruleset requires a pull request and the eight checks before a merge (section 6).

Status: **workflows `CI` e `CodeQL` em execução** (`FND-08`, `FND-09`) em todo Pull Request e em
`main`; crescem junto com o código. A **`main` está protegida** desde 2026-12-26: PR
obrigatório e oito checks (seção 6.3.1, `EXT-06`). Execuções reais: [checklist](../PROJECT_CHECKLIST.md#pipeline-no-github-actions).
Convenções de branch, commit e PR: [`.junie/guidelines_git.md`](../../.junie/guidelines_git.md).

## 1. Princípios

1. **Gate vermelho bloqueia merge.** Sem exceção silenciosa; exceção registrada tem
   justificativa, responsável e prazo.
2. **Progressivo.** Um job só existe quando o componente que ele verifica existe. Job que não
   verifica nada não é criado para "parecer completo".
3. **O CI é a fonte de evidência** das suítes que não cabem na máquina de 4 GB.
4. **Reprodutível.** Actions fixadas por SHA de commit; versões de ferramentas vindas do
   repositório (`.nvmrc`, toolchain do Gradle, catálogo de versões).
5. **Menor privilégio.** `permissions` mínimas por job; nenhum segredo em PR de fork; nenhum
   segredo de sandbox em workflow de PR.
6. **Nenhuma chamada ao provedor de pagamento** em pipelines automáticos.
7. **O gate executa; não reaproveita.** O job `backend` roda com `--no-build-cache`: todo teste é
   executado sobre o commit em revisão. O build cache do Gradle continua ligado no
   desenvolvimento local, onde o ciclo rápido importa, e por isso todo arquivo do repositório
   que um teste lê é entrada declarada da tarefa (`.junie/guidelines_testing.md`, seção 13).
8. **Dependências vêm do cache; só `main` escreve nele** (`FND-13`). O cache de dependências do
   Gradle (`setup-gradle`) e o cache de camadas da imagem (BuildKit, backend `gha`) são gravados
   apenas por `push` em `main` e lidos por PRs, que nunca gravam: código em revisão não planta
   conteúdo que `main` reaproveita. **O JAR é construído uma vez**: o job `backend` empacota as
   classes que testou e o entrega ao job da imagem, que substitui o estágio `build` do
   Dockerfile por esse arquivo (`build-contexts`). O build da imagem no CI não roda Gradle nem
   baixa nada do Maven Central, e a imagem contém exatamente o que os testes aprovaram. Localmente,
   o mesmo Dockerfile compila do código, com a camada de dependências separada
   (`resolveImageDependencies`) e o empacotamento `--offline`. Um cache ausente não reprova o
   job. Sem mirror não oficial, sem retry, sem desligar a
   verificação dos lockfiles. Cache só guarda artefatos públicos: nenhum segredo, credencial ou
   `.env` entra em camada ou em cache. O passo de patches do sistema operacional da imagem não
   fica congelado pelo cache: a data UTC entra na chave dele (`OS_PATCH_DATE`), e ele é refeito no
   primeiro build de cada dia.

## 2. Pull Request

| Job | Conteúdo | Existe a partir de |
|---|---|---|
| `naming` | Verificação da regra de nomenclatura (regex de `.junie/guidelines_git.md`) | `FND-08` |
| `backend` | `./gradlew clean check --no-build-cache` na raiz do repositório: formatação (Spotless), `test` (unitários e ArchUnit, sem Docker), `integrationTest` (Testcontainers, PostgreSQL real), verificação de lockfiles e SBOM em CycloneDX, publicado como artefato. Dentro do `integrationTest` ficam também o contrato (OpenAPI gerado × arquivo versionado em `openapi/`, `API-03`) e a aplicação das migrations sobre o estado da versão anterior (`MigrationUpgradeIntegrationTest`, `FND-14`). O job empacota o JAR que o job `image` usa | `FND-08` |
| `frontend` | **Em execução desde o `WEB-01`** (check `Frontend lint, tests and build`). Dentro da imagem `node` fixada por digest: `npm ci` (lockfile com hash de integridade por pacote), lint de JavaScript, CSS e HTML, formatação, testes de módulos, build de produção e `npm audit --audit-level=high`. O contrato (`openapi/`), o tema e o realm do Keycloak (`infra/keycloak/`) e o `compose.yaml` entram no container só para leitura, porque testes de módulo os comparam com a interface. Depois, na imagem oficial do Playwright fixada por digest e com o Node 22 do projeto (o passo falha se a versão em uso não for a fixada): testes de navegador sobre o build (Chromium, tamanhos de desktop e de telefone, com verificação de acessibilidade). Publica o build (`frontend-dist`) e a evidência dos testes. O job `image` depende dele e monta a imagem com esse mesmo build | `WEB-01` |
| `image` | Depende de `backend` e `frontend`. Constrói a imagem, identificada pelo SHA do commit, com o JAR e a interface que os dois jobs testaram; varre a imagem com o Trivy; sobe PostgreSQL, Keycloak, o job de migração e a aplicação; executa o smoke test (saúde, sessão, endpoints autenticados, M2M) e, na imagem do Playwright, as jornadas de navegador contra a aplicação e o Keycloak reais (`npm run e2e:runtime`). Nenhum passo publica a imagem | `FND-08`; jornadas desde a auditoria de aderência (`WEB-12`) |
| `codeql` | Análise estática em dois jobs: `Analyze (java-kotlin)`, com o build do backend, e `Analyze (javascript-typescript)`, sobre o código-fonte da interface sem instalar dependências (os pacotes de terceiros ficam com o Trivy e o `npm audit`). Consultas `security-extended` nos dois | `FND-09`; JavaScript desde o `WEB-01` |
| `secrets` | Gitleaks sobre todo o histórico | `FND-09` |
| `pre-push-gate` | Autoteste do hook local de push, em repositório e remoto descartáveis | `INC-02` |
| `dependencies` | Trivy sobre lockfiles, Dockerfile e Compose | `FND-09` |
| `infrastructure-images` | Trivy sobre as imagens de PostgreSQL e Keycloak nos digests de `versions.lock`; achado HIGH/CRITICAL com correção falha o job, salvo declaração OpenVEX `not_affected` por vulnerabilidade, presa ao digest, com a evidência ([triagem](../architecture/STACK.md), seção 7.6) | `SEC-04` (`L4`) |

Relatórios de teste e de scanners são publicados como artefatos do workflow.

## 3. Branch principal

Cada commit que chega a `main` tem execução própria de `CI` e `CodeQL`: o grupo de concorrência
dos workflows é o commit em `push` e o PR (`refs/pull/<n>/merge`) em `pull_request`, e só em `pull_request` uma
execução superada é cancelada (`FND-12`). Com um grupo por branch, integrar vários PRs em
sequência cancelava a execução de cada commit intermediário, que ficava sem veredito.

A `main` executa os mesmos jobs do Pull Request, sem nenhum exclusivo: imagem, smoke test, jornadas de
navegador e aplicação das migrations sobre a versão anterior também rodam em todo PR, antes do merge.
A diferença é que só a `main` grava os caches (princípio 8) e publica nela os alertas do CodeQL. O
registro das evidências no [checklist](../PROJECT_CHECKLIST.md) é manual.

Publicação de imagem em registry, criação de tag de release e qualquer deploy **exigem
autorização explícita** e não fazem parte dos workflows automáticos iniciais.

## 4. Execuções sob demanda

Nenhuma destas execuções é um workflow do GitHub: são scripts que uma pessoa roda.

| Execução | Como | Observação |
|---|---|---|
| Performance (k6) | `scripts/performance/load-test.sh` | Ambiente e parâmetros registrados com o resultado |
| Backup e restore | `scripts/operations/recovery-lab.sh` | Bancos descartáveis em containers próprios |
| Disparo dos alertas | `scripts/observability-alerts-demo.sh` | Profile `observability` do Compose |
| Homologação de sandbox de pagamentos | Ainda não existe: depende da conta de sandbox (`EXT-03`) | Exigirá aprovação e segredos de sandbox; nunca em PR |

## 5. Ordem de introdução

```mermaid
flowchart LR
    A["Build + unitários + ArchUnit + Spotless"] --> B["Integração com PostgreSQL"]
    B --> C["Scanners e SBOM"]
    C --> D["Contrato OpenAPI"]
    D --> E["Frontend: lint, testes, build"]
    E --> F["E2E com Keycloak e Playwright"]
    F --> G["Imagem por SHA, smoke, migration upgrade"]
```

## 6. Configuração do repositório

Estado conferido pela API do GitHub em 2026-12-21: `main` existe e recebe Pull Requests; o
branch padrão ainda é `claude/quirky-gauss-50f6dz`; `main` **não está protegida** e não há ruleset;
merge commit, squash e rebase estão habilitados. Como o branch padrão não é `main`, cada entrega
foi seguida de um PR `main` → `claude/quirky-gauss-50f6dz` (PRs 18, 20, 24 e 26) só para
mantê-lo em dia: o passo 6.1 elimina essa necessidade. Os workflows
rodam em todo PR, mas nenhum check é obrigatório, então nada impede integrar um PR vermelho, sem
revisão ou fora de ordem (`R-10`). A configuração abaixo é administrativa e fica com o
responsável pelo repositório (`EXT-06`); a automação não a altera. O merge é sempre uma decisão
humana.

**Atualização de 2026-12-21, depois dos PRs 31 e 32 (`main` em `a452e04`, CI e CodeQL verdes):**

- **PR 30 fechado sem merge** (por autorização do responsável). Era a sincronização
  `main` → `claude/quirky-gauss-50f6dz` e passou a acusar conflito. Causa raiz: as próprias
  sincronizações (PRs 18, 20, 24) e o PR 26, integrado direto na branch antiga, criaram histórico
  cruzado. As duas branches têm dois ancestrais comuns (`0d3e405` e `b56dcbc`). O Git local mescla
  sem conflito usando uma base virtual, mas a verificação do GitHub usa uma base única e acusa
  conflito (com `b56dcbc`: `ci.yml` e o checklist; com `0d3e405`: dezenas de arquivos). Nenhum
  conteúdo se perdeu: a árvore da branch antiga é idêntica à do commit `1c0dc84` da `main`,
  `git cherry` não aponta nenhum patch ausente e todos os 484 arquivos dela existem com o mesmo
  conteúdo no histórico da `main`. As duas branches foram mantidas.
- **Troca da branch padrão:** autorizada pelo responsável, mas **recusada à automação** pelo proxy
  da sessão (`Repository settings writes are not permitted through this proxy`, HTTP 403), apesar
  de a API relatar permissão de administrador. Continua com o responsável, pelo passo 6.1. Enquanto
  a branch padrão não for `main`, novos PRs de sincronização podem reaparecer: devem ser fechados
  sem merge, nunca resolvidos com merge da branch antiga em `main`.

**Atualização de 2026-12-21, depois do PR 34 (`main` em `f4c0640`):** a previsão acima se
confirmou. Logo depois do merge do PR 34 surgiram o PR 35 (`feat/organization-memberships` → branch
antiga, aberto pelo botão "Compare & pull request", fechado sem merge com autorização) e o PR 36
(`main` → branch antiga, aberto). Nenhum tem conteúdo exclusivo. A autorização expressa para a
troca da branch padrão e para o ruleset foi renovada, e o proxy recusou de novo (HTTP 403). Os
passos 6.1 e 6.2 continuam com o responsável, e a regra de destino dos PRs passou a valer como
diretriz permanente (`.junie/guidelines_git.md`, seção 2.1).

**Atualização de 2026-12-22:** o passo 6.1 foi aplicado pelo responsável: `main` é a branch padrão.
O passo 6.2 está incompleto: existe um ruleset `main-protection`, mas com `enforcement: disabled`,
sem branch alvo e só com as regras de exclusão e de force push, então a proteção efetiva de `main`
continua vazia. Faltam ativá-lo, apontá-lo para `main` e acrescentar pull request obrigatório com
resolução de conversas, merge commit e os seis checks da tabela acima. O PR 36 (`main` → branch
antiga) foi fechado sem merge, com autorização.

### 6.1 Tornar `main` o branch padrão

1. Repositório → **Settings** → **General** → seção **Default branch**.
2. Botão de troca (⇄) → escolher `main` → **Update**.
3. Confirmar em **I understand, update the default branch**.

Efeito: novos PRs passam a propor `main` como base, clones e sessões novas partem de `main`, e o
PR que propõe `main` → `claude/quirky-gauss-50f6dz` perde o sentido e pode ser fechado sem merge.

### 6.2 Proteger `main` com um ruleset

1. **Settings** → **Rules** → **Rulesets** → **New ruleset** → **New branch ruleset**.
2. **Ruleset name:** `main-protection`. **Enforcement status:** `Active`.
3. **Target branches** → **Add target** → **Include default branch** (depois do passo 6.1) ou
   **Include by pattern** com `main`.
4. Marcar as regras:

| Regra | Valor | Por quê |
|---|---|---|
| Restrict deletions | Ligada | `main` não pode ser apagada |
| Block force pushes | Ligada | Histórico publicado não é reescrito |
| Require a pull request before merging | Ligada; **Required approvals: 0**; **Require conversation resolution before merging** ligada | Sem push direto. Com um único mantenedor, exigir 1 aprovação impediria qualquer merge: o GitHub não aceita a aprovação do próprio autor. Subir para 1 quando houver um segundo revisor |
| Require status checks to pass | Ligada; **Require branches to be up to date before merging** ligada | O gate vale para o resultado da integração, não só para o branch isolado. Custo: reexecução do pipeline quando `main` avança |
| Require linear history | **Desligada** | A integração usa merge commit, que preserva os SHAs citados na documentação e os PRs empilhados. Ligá-la forçaria squash ou rebase |

5. Em **Require status checks to pass** → **Add checks**, adicionar exatamente estes nomes (são
   os nomes dos jobs, como aparecem na aba Checks de um PR):

| Check obrigatório | Workflow | O que barra |
|---|---|---|
| `Naming gate` | `CI` | Rótulo cronológico numerado em qualquer arquivo |
| `Backend build and tests` | `CI` | Formatação, unitários, ArchUnit, integração com PostgreSQL real, lockfiles, SBOM |
| `Secret scan (Gitleaks)` | `CI` | Segredo versionado |
| `Dependency and configuration scan (Trivy)` | `CI` | Vulnerabilidade alta ou crítica em dependência; configuração insegura |
| `Container image, vulnerability scan and smoke test` | `CI` | Imagem que não constrói, com vulnerabilidade alta ou crítica, ou que não sobe e não responde |
| `Infrastructure image scan (PostgreSQL, Keycloak)` | `CI` | Vulnerabilidade alta ou crítica corrigível nas imagens de terceiros que o Compose roda, sem declaração VEX que a justifique |
| `Pre-push gate self-test` | `CI` | Hook local que deixa de barrar o que deve |
| `Analyze (java-kotlin)` | `CodeQL` | Análise estática que não conclui |

6. **Não** adicionar ninguém em **Bypass list**. Salvar em **Create**.

O check `CodeQL` (resultado publicado pelo code scanning, diferente do job `Analyze`) só deve
virar obrigatório **depois** da triagem `EXT-07`: enquanto os alertas de CSRF estiverem abertos,
qualquer PR que altere aquelas linhas ou acrescente uma cadeia sem o token fica vermelho nesse check.

### 6.3 Pedido de autorização

A integração desta sessão tem permissão de administrador no repositório, mas **não aplica**
configuração administrativa sem autorização explícita. Lista verificada em 2026-12-21,
depois do PR 29, quando eram seis os checks; os oito atuais estão na seção 6.3.1. Autorizada, ela
executaria exatamente isto, nesta ordem:

| # | Alteração | Chamada | Impacto |
|---|---|---|---|
| 1 | `main` vira a branch padrão | `PATCH /repos/GuilhermeDoSantoss/nexus-saas` com `default_branch=main` | Novos PRs passam a mirar `main` por padrão; acabam as sincronizações `main` → `claude/quirky-gauss-50f6dz` (PRs 18, 20, 24, 26, 30); a análise do CodeQL na `main` vira a referência da aba Security, o que pode reapresentar os alertas do `EXT-07` em `main` |
| 2 | Ruleset `main-protection` (`target=branch`, `enforcement=active`, condição `refs/heads/main`, sem `bypass_actors`) | `POST /repos/GuilhermeDoSantoss/nexus-saas/rulesets` | Ver regras abaixo |
| 2a | Regra `deletion` | — | `main` não pode ser apagada |
| 2b | Regra `non_fast_forward` | — | Nenhum force push em `main` |
| 2c | Regra `pull_request`: `required_approving_review_count=0`, `required_review_thread_resolution=true`, `allowed_merge_methods=["merge"]` | — | Toda mudança chega por PR; como você é o único mantenedor, nenhuma aprovação é exigida (o GitHub não deixa o autor aprovar o próprio PR); conversas abertas bloqueiam o merge; só merge commit, preservando o histórico das entregas |
| 2d | Regra `required_status_checks` com `strict_required_status_checks_policy=true` e os seis checks: `Naming gate`, `Backend build and tests`, `Secret scan (Gitleaks)`, `Dependency and configuration scan (Trivy)`, `Container image, vulnerability scan and smoke test`, `Analyze (java-kotlin)` | — | Nenhum merge com check vermelho ou ausente. Os seis rodam em todo PR, sem filtro de caminho (`ci.yml` e `codeql.yml` disparam em `pull_request` sem `paths`), então nenhum PR fica bloqueado esperando um check que não roda. `strict` exige a branch atualizada com `main`: em PRs empilhados, um `Update branch` e uma nova execução do pipeline depois de cada merge |
| 3 | Conferência | `GET` do repositório e do ruleset | Resultado registrado no checklist antes de marcar `EXT-06` |

Fora da lista, de propósito:

- O check `CodeQL` (publicado pela análise, diferente do job `Analyze (java-kotlin)`) **não** é
  exigido. Ele falha quando um PR introduz alerta acima do limiar, e os alertas do `EXT-07`
  ainda não foram triados; exigi-lo poderia bloquear PRs que tocam as cadeias HTTP antes da sua
  decisão. Pode entrar depois da triagem.
- Nenhuma branch é apagada; o fechamento do PR 30 é seu.
- Nenhum ator de bypass: numa emergência, você edita ou desativa o ruleset, e a mudança fica
  registrada no histórico de configuração.
- Squash e rebase continuam habilitados nas configurações do repositório; o ruleset é que restringe
  `main` a merge commit. Desabilitá-los no repositório é opcional.

### 6.3.1 Passo a passo para proteger a `main` (`EXT-06`)

**Aplicado pelo responsável em 2026-12-26 e conferido pela API em 2026-12-27:** o ruleset
`main-protection` (id 30183177) está com `enforcement=active`, aponta para a branch padrão (`main`) e
não tem exceções. `GET /repos/.../rules/branches/main` lista `deletion`, `non_fast_forward`,
`pull_request` (só merge commit, conversas resolvidas, nenhuma aprovação exigida) e
`required_status_checks` com os oito contextos abaixo, todos do GitHub Actions e com a branch
atualizada. Falta do `EXT-06` só o relato privado de vulnerabilidades (seção 6.4).

O passo a passo continua aqui para refazer ou conferir a configuração. A sessão só lê o ruleset: a
escrita é recusada pelo proxy (`403`).

**Onde:** <https://github.com/GuilhermeDoSantoss/nexus-saas/settings/rules/30183177>

| Campo | Valor |
|---|---|
| Ruleset Name | `main-protection` |
| Enforcement status | **Active** |
| Bypass list | Vazia |
| Target branches → Add target → Include by pattern | `main` |
| Restrict deletions | Marcado |
| Block force pushes | Marcado |
| Require a pull request before merging | Marcado; *Required approvals* = 0; *Require conversation resolution before merging* marcado; *Allowed merge methods* = só **Merge** |
| Require status checks to pass | Marcado; *Require branches to be up to date before merging* marcado; os oito checks abaixo |

**Os oito checks obrigatórios**, todos com fonte **GitHub Actions** (app id 15368). Rodam em todo PR, sem
filtro de caminho, e passaram na `main` em `078b469`:

| Nome exato | O que garante |
|---|---|
| `Naming gate` | Nomenclatura por capacidade |
| `Backend build and tests` | Formatação, testes unitários, arquitetura e integração |
| `Secret scan (Gitleaks)` | Nenhum segredo no histórico |
| `Dependency and configuration scan (Trivy)` | Dependências e Dockerfile |
| `Container image, vulnerability scan and smoke test` | Imagem da aplicação, e o ambiente sobe |
| `Infrastructure image scan (PostgreSQL, Keycloak)` | Imagens de terceiros nos digests fixados |
| `Pre-push gate self-test` | O hook local barra o que deve barrar |
| `Analyze (java-kotlin)` | Análise do CodeQL |

Um nono check, `CodeQL` (fonte *GitHub Advanced Security*), aparece só em commits de PR e resume os alertas novos.
É opcional.

**Dois checks novos ainda não obrigatórios (`EXT-08`, ação do responsável).** O `WEB-01` criou
`Frontend lint, tests and build` (workflow `CI`) e `Analyze (javascript-typescript)` (workflow
`CodeQL`). Eles rodam em todo PR e na `main`, mas só passam a barrar o merge quando entrarem na
lista do ruleset; até lá, um PR com a interface quebrada seria barrado apenas de forma indireta,
porque o job da imagem depende do job do frontend. Para incluir: no mesmo ruleset
`main-protection`, *Require status checks to pass* → *Add checks* → buscar os dois nomes com fonte
*GitHub Actions* → *Save changes*. Só é possível escolhê-los depois de terem rodado uma vez, o que
já aconteceu: rodaram no PR 97 e no merge dele (`6915497`), com sucesso. Um PR aberto no momento da
mudança só fica preso se os dois checks ainda não tiverem rodado nele; todo PR criado depois do
`WEB-01` os roda. Depois de salvar, `GET .../rules/branches/main` deve listar dez contextos.

**Passos:**

1. Abrir o link e, em *Enforcement status*, escolher *Active*.
2. Em *Target branches*, *Add target* → *Include by pattern* → `main`.
3. Conferir *Restrict deletions* e *Block force pushes*, já marcados.
4. Marcar *Require a pull request before merging* com os valores da tabela.
5. Marcar *Require status checks to pass* e *Require branches to be up to date before merging*.
6. Em *Add checks*, buscar cada um dos oito nomes e escolher a opção com fonte *GitHub Actions*.
7. *Save changes*.

**Validação depois de salvar:** `GET /repos/GuilhermeDoSantoss/nexus-saas/rules/branches/main` deve listar `deletion`,
`non_fast_forward`, `pull_request` e `required_status_checks` com os oito contextos; o próximo PR
deve mostrar os oito como *Required* e o botão de merge bloqueado até ficarem verdes.

### 6.3.2 Alertas do CodeQL (`EXT-07`)

A API de code scanning responde `403` a esta integração, então a triagem é feita na interface.

**Alertas do CodeQL (`EXT-07`):** são três, um por cadeia que desliga a proteção CSRF. A revisão de cada
um, com o texto de dispensa, está em [cadeias HTTP, seção
5](../security/HTTP_SECURITY_CHAINS.md#5-alertas-do-codeql). Um quarto, o alerta 13 (cadeia das
notificações do provedor), foi corrigido no código, e a história dele está na [seção 5.5](../security/HTTP_SECURITY_CHAINS.md#55-cadeia-das-notificações-do-provedor-pay-05-2026-12-30).

Os três ficam em `HttpSecurityConfiguration.java`. Linhas na `main` desde `fe5b28b`:

| Cadeia | Linha |
|---|---|
| `managementSecurityFilterChain` | 176 |
| `integrationApiSecurityFilterChain` | 234 |
| `defaultSecurityFilterChain` | 479 |

Passo a passo na aba Security:

1. Abrir *Security* → *Code scanning*, filtrar por `is:open` e pela regra "Disabled Spring CSRF
   protection".
2. Em cada alerta, conferir que o arquivo e a linha batem com a tabela acima. Um alerta em
   outra linha ou em outro arquivo **não** deve ser dispensado: avise a sessão para reanalisá-lo.
3. *Dismiss alert* → **Won't fix**, com o comentário correspondente da tabela.

### 6.4 Relato privado de vulnerabilidades

**Settings** → **Advanced Security** → **Private vulnerability reporting** → **Enable**. Conferido em
2026-12-27: ainda desligado (`GET /repos/.../private-vulnerability-reporting` responde
`enabled=false`).

### 6.5 Como provar que a proteção funciona

Workflow verde em um PR **não** prova que a regra de proteção existe. A prova é um PR com um
check obrigatório vermelho e o botão de merge bloqueado. Ainda **não observada**: nenhum PR teve check
vermelho depois que a regra foi ativada, e não se cria um PR quebrado só para isso.

## 7. Riscos

| Risco | Mitigação |
|---|---|
| Pipeline lento desestimula PRs pequenas | Cache do Gradle e do npm; jobs paralelos; E2E completo apenas na branch principal se necessário |
| Limite de requisições do Maven Central (HTTP 429) reprova jobs que não mudaram o build | Princípio 8: cache de dependências e de camadas gravado por `main`, empacotamento offline na imagem (`FND-13`) |
| Testes instáveis | Flaky é defeito: corrige-se o teste ou o código; nunca desabilitar para obter verde |
| Limite de minutos do GitHub Actions | Medir consumo; mover execuções pesadas para gatilho manual |
| Segredos expostos em log | Mascaramento; nenhum `echo` de variável; revisão de workflow como código |
| Diferença entre imagens do CI e locais | Mesmas tags e digests do Compose |
