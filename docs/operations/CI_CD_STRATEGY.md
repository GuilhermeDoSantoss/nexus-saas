# Estratégia de CI/CD

> **Summary (EN):** Progressive GitHub Actions pipelines. Pull requests run every gate that
> applies to the components that already exist; the main branch re-runs the gates, builds the
> image tagged by commit SHA and runs smoke, E2E and migration-upgrade checks. No pipeline exists
> yet.

Status: **estratégia definida; nenhum workflow criado.** Os workflows nascem na microtarefa
`FND-08` e crescem junto com o código.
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

## 2. Pull Request

| Job | Conteúdo | Existe a partir de |
|---|---|---|
| `naming` | Verificação da regra de nomenclatura (regex de `.junie/guidelines_git.md`) | `FND-08` |
| `backend` | `./gradlew clean check` na raiz do repositório: formatação (Spotless), `test` (unitários e ArchUnit, sem Docker), `integrationTest` (Testcontainers, PostgreSQL real), verificação de lockfiles | `FND-08` |
| `contract` | OpenAPI gerado × arquivo versionado em `openapi/` | `API-03` |
| `frontend` | `npm ci`, lint (JS, CSS, HTML), testes de módulos, build de produção | `WEB-01` |
| `e2e` | Aplicação + PostgreSQL + Keycloak + Playwright (desktop e mobile) | `WEB-12` |
| `codeql` | Análise estática de Java e JavaScript | `FND-09` |
| `gitleaks` | Varredura de segredos | `FND-09` |
| `trivy` | Dependências, configuração e imagem | `FND-09` |
| `sbom` | CycloneDX, publicado como artefato | `FND-09` |

Relatórios de teste e de scanners são publicados como artefatos do workflow.

## 3. Branch principal

Reexecuta todos os gates e acrescenta:

| Job | Conteúdo |
|---|---|
| `image` | Build da imagem identificada pelo SHA do commit |
| `smoke` | Sobe a imagem com PostgreSQL e Keycloak; verifica health e um endpoint autenticado |
| `migration-upgrade` | Aplica as migrations sobre um banco no estado da versão anterior e valida o resultado |
| `e2e-full` | Jornadas completas |
| `evidence` | Publica relatórios e registra as evidências referenciadas no checklist |

Publicação de imagem em registry, criação de tag de release e qualquer deploy **exigem
autorização explícita** e não fazem parte dos workflows automáticos iniciais.

## 4. Execuções sob demanda

| Workflow | Gatilho | Observação |
|---|---|---|
| Performance (k6) | Manual | Ambiente e parâmetros registrados com o resultado |
| Backup e restore | Manual | Ambiente isolado |
| Homologação de sandbox de pagamentos | Manual, com aprovação | Usa segredos de sandbox; nunca em PR |
| Observabilidade e integrações P1 completas | Manual ou agendado | Profiles `observability` e `integration` do Compose |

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

## 6. Proteção da branch principal

Proposta, a configurar pelo responsável pelo repositório: PR obrigatório, gates obrigatórios,
histórico linear, sem push direto, sem force-push. O merge é sempre uma decisão humana.

## 7. Riscos

| Risco | Mitigação |
|---|---|
| Pipeline lento desestimula PRs pequenas | Cache do Gradle e do npm; jobs paralelos; E2E completo apenas na branch principal se necessário |
| Testes instáveis | Flaky é defeito: corrige-se o teste ou o código; nunca desabilitar para obter verde |
| Limite de minutos do GitHub Actions | Medir consumo; mover execuções pesadas para gatilho manual |
| Segredos expostos em log | Mascaramento; nenhum `echo` de variável; revisão de workflow como código |
| Diferença entre imagens do CI e locais | Mesmas tags e digests do Compose |
