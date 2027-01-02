# Guia visual da arquitetura

A arquitetura do Nexus explicada por diagramas, do produto ao pipeline: o que cada imagem mostra, qual
garantia ela descreve e onde está o detalhe. As marcas de borda usadas nos diagramas estão em
[capacidades e situação](../product/CAPABILITIES.md).

> **English summary:** The architecture of Nexus told by its diagrams: product, containers, modules,
> tenant isolation, organization onboarding, projects within the plan limit, team administration, error
> contract and CI pipeline. Every image is rendered from a versioned source.

Cada imagem é gerada a partir de um arquivo-fonte versionado, por
[`scripts/render-diagrams.sh`](../../scripts/render-diagrams.sh), em variante clara e escura; a página
mostra a que combina com o tema do leitor. Clique em uma imagem para abri-la no tamanho natural.
O índice com todas as visões, inclusive as que ainda serão produzidas, está em
[`docs/architecture/diagrams/`](diagrams/README.md).

## 1. O produto e o que já está de pé

O produto completo tem cinco capacidades de negócio e duas garantias que valem para toda operação:
isolamento entre organizações e controle de acesso. Organizações, projetos e tarefas, planos e
auditoria já existem no backend e são usados pela API, sob as duas garantias. A interface web tem a
fundação, a camada que conversa com a API, a landing page e as telas de organizações, membros e
convites, projetos e tarefas, dashboard, plano e consumo, auditoria e configurações. O Proprietário
contrata o PRO por uma tela própria, com Pix, cartão de crédito ou cartão de débito. A integração com
o PagBank está em validação: o adaptador existe e segue a documentação oficial, mas ainda não fez
nenhuma chamada ao provedor, e o débito vem desligado nele.

<p align="center">
  <a href="diagrams/rendered/01-product-overview.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/01-product-overview.dark.svg">
      <img src="diagrams/rendered/01-product-overview.light.svg" width="800" alt="Visão geral do produto. Cinco papéis de pessoas e um integrador usam, pelas telas e pela API, as capacidades de organizações, projetos e tarefas, planos e quotas, auditoria e contratação do PRO por Pix, cartão de crédito e cartão de débito, marcadas como implementadas; o boleto aparece como planejado. Elas operam sempre sob duas garantias, isolamento entre organizações e controle de acesso, também implementadas, construídas sobre a fundação executável: build, segurança HTTP, erros RFC 9457, contexto de tenant por transação, roles do banco, CI e a interface web. O PagBank aparece como integração em validação.">
    </picture>
  </a>
</p>

Ampliar: [claro](diagrams/rendered/01-product-overview.light.svg) ·
[escuro](diagrams/rendered/01-product-overview.dark.svg) ·
[fonte](diagrams/source/01-product-overview.mmd) ·
aprofundar: [visão do produto](../product/PRODUCT_VISION.md), [PRD](../product/PRD.md)

## 2. Os containers

Uma aplicação Spring Boot, um PostgreSQL e um Keycloak. O banco tem roles separadas: a de
migrations é usada só pelo job de migrations, que aplica o changelog antes de a aplicação iniciar e
termina; a aplicação recebe apenas a de runtime, sem posse de objetos e sem `BYPASSRLS`
([ADR-018](../adr/ADR-018-separate-migration-job.md)).
A interface web é servida pela própria aplicação, na mesma origem do BFF (login pelo navegador e
sessão). A observabilidade é um profile opcional do Compose; a cobrança pelo PagBank está
em validação, com o adaptador pronto e nenhuma chamada feita; worker, fila e cache são futuros.

<p align="center">
  <a href="diagrams/rendered/03-c4-container.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/03-c4-container.dark.svg">
      <img src="diagrams/rendered/03-c4-container.light.svg" width="700" alt="Diagrama C4 de containers. Implementados: a interface web, servida pela aplicação; a aplicação Spring Boot, com a API do navegador, a API de integração e as probes; o job de migração; o PostgreSQL acessado por roles separadas de migrations e de runtime, com Row-Level Security forçada; a validação de JWT contra o Keycloak; e a observabilidade, como profile opcional. Em validação: a cobrança pelo PagBank, com o adaptador pronto e nenhuma chamada ao sandbox. Futuros: worker, RabbitMQ e Redis.">
    </picture>
  </a>
</p>

Ampliar: [claro](diagrams/rendered/03-c4-container.light.svg) ·
[escuro](diagrams/rendered/03-c4-container.dark.svg) ·
[fonte](diagrams/source/03-c4-container.mmd) ·
aprofundar: [C4](C4/README.md),
[ADR-001](../adr/ADR-001-modular-monolith.md)

## 3. Os módulos do monólito

Um módulo por capacidade de negócio. Módulos só conversam por `application.usecase` e
`application.dto` do módulo dono, ou pelo `shared`; nenhum lê tabelas de outro. Essas regras não
são convenção: o ArchUnit as verifica a cada build, e uma violação quebra o build. Hoje há código
em `bootstrap`, `shared`, `access`, `organizations`, `projects`, `entitlements` e `audit`;
`payments` cria, confirma, reconcilia e lista cobranças com um provedor simulado, ou por Pix e cartão
no sandbox do PagBank (adaptador pronto, ainda não homologado), e `integrations` tem apenas a declaração do pacote.

<p align="center">
  <a href="diagrams/rendered/05-modular-monolith-modules.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/05-modular-monolith-modules.dark.svg">
      <img src="diagrams/rendered/05-modular-monolith-modules.light.svg" width="660" alt="Módulos do monólito modular. Implementados: bootstrap, que compõe a aplicação e contém segurança HTTP, erros HTTP, observabilidade e as páginas da interface web; shared, com contratos de use case, erros de domínio, contexto de tenant por transação e contrato de autorização; e os módulos access, organizations, projects, entitlements e audit, ligados por setas contínuas onde a dependência já existe no código. Em validação: payments, que cria, confirma, reconcilia e lista cobranças com um provedor simulado ou, por Pix e cartão, no sandbox do PagBank. Futuro: integrations. Um bloco lista as regras verificadas pelo ArchUnit.">
    </picture>
  </a>
</p>

Ampliar: [claro](diagrams/rendered/05-modular-monolith-modules.light.svg) ·
[escuro](diagrams/rendered/05-modular-monolith-modules.dark.svg) ·
[fonte](diagrams/source/05-modular-monolith-modules.mmd) ·
aprofundar: [camadas dentro de um módulo](diagrams/rendered/06-clean-architecture-layers.light.svg),
[`ARCHITECTURE.md`](ARCHITECTURE.md)

## 4. Isolamento entre organizações

Duas empresas usam a mesma plataforma e o mesmo banco sem compartilhar dados. Quem decide quais
linhas cada pedido alcança é o próprio PostgreSQL, por Row-Level Security: mesmo uma consulta
sem filtro devolve só as linhas da empresa de quem pede.

<p align="center">
  <a href="diagrams/rendered/35-shared-platform-separate-data.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/35-shared-platform-separate-data.dark.svg">
      <img src="diagrams/rendered/35-shared-platform-separate-data.light.svg" width="560" alt="Duas empresas, uma plataforma, dados separados. A Empresa A e a Empresa B usam o Nexus SaaS e um único banco de dados. A regra no próprio banco, implementada, faz cada pedido alcançar só as linhas da própria empresa; vale para projetos, tarefas, membros, planos e pagamentos.">
    </picture>
  </a>
</p>

Provado com PostgreSQL real, a role da aplicação e tabelas de teste: cada organização vê e grava
só o que é seu; leitura, alteração e exclusão dirigidas à outra não alcançam nenhuma linha;
gravar para a outra falha; sem contexto nada é visível. Toda tabela com `tenant_id` precisa ter a
forma canônica, ou o build falha. Sobre as tabelas reais, um cenário com três organizações e quatro
pessoas prova pelos casos de uso que o dono de uma empresa é só membro na outra, que removidos e
organizações suspensas não abrem nada, e cada recusa tem um controle positivo; o build também fixa o
privilégio efetivo de cada role do banco e mede os planos de execução com a política de RLS
([garantia de isolamento](ISOLATION_ASSURANCE.md)).

Ver de ponta a ponta: [isolamento de A e B com RLS](diagrams/rendered/12-tenant-isolation-row-level-security.light.svg)
([escuro](diagrams/rendered/12-tenant-isolation-row-level-security.dark.svg)) ·
aprofundar: [forma obrigatória, provas e trade-offs](TENANT_ROW_LEVEL_SECURITY.md)

### O contexto de tenant por transação

Toda transação que toca dados de uma organização passa por uma única porta,
`TenantTransactionRunner`. O adapter abre a transação, executa
`select set_config('app.tenant_id', ?, true)` na mesma conexão antes de qualquer consulta e só
então roda o trabalho. O valor é local à transação: o PostgreSQL o descarta no commit e no
rollback, então uma conexão devolvida ao pool não carrega o tenant anterior.

O que a implementação garante hoje, provado com PostgreSQL real:

- **Falha fechada:** sem contexto válido, nenhuma consulta é executada.
- **Sem troca silenciosa:** tentar mudar de tenant dentro de uma transação ativa condena a
  transação.
- **Sem vazamento pelo pool:** a sequência A → B → A em uma única conexão física e a execução
  concorrente entre tenants não deixam resíduo.

Quem cria o contexto é o resolvedor de tenant, depois de validar a membership (seção seguinte).
Ter o contexto não é prova de autorização para a ação; ele só delimita o que o banco deixa a
transação enxergar.

<p align="center">
  <a href="diagrams/rendered/34-tenant-transaction-context.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/34-tenant-transaction-context.dark.svg">
      <img src="diagrams/rendered/34-tenant-transaction-context.light.svg" width="680" alt="Contexto de tenant por transação. Um use case chama a porta TenantTransactionRunner. Dentro do adapter JdbcTenantTransactionRunner, implementado, a sequência é: recusar contexto ausente ou troca de tenant, vincular o tenant com set_config local à transação, executar o trabalho e confirmar. Uma violação ou um commit recusado levam a rollback. As policies de RLS que leem o parâmetro têm forma canônica exigida por verificação de catálogo.">
    </picture>
  </a>
</p>

Ampliar: [claro](diagrams/rendered/34-tenant-transaction-context.light.svg) ·
[escuro](diagrams/rendered/34-tenant-transaction-context.dark.svg) ·
[fonte](diagrams/source/34-tenant-transaction-context.mmd) ·
aprofundar: [desenho, alternativas e trade-offs](TENANT_TRANSACTION_CONTEXT.md),
[runbook de suspeita de vazamento](../operations/runbooks/tenant-context-leak-investigation.md)

### Uma pessoa, várias empresas

Uma consultora pode atender uma agência digital e uma consultoria que usam o Nexus SaaS. Ela é
**uma** identidade global, chaveada pelo emissor e pelo sujeito do token do Keycloak, nunca pelo
e-mail, com uma membership em cada empresa e um papel diferente em cada uma. Ser registrada não
concede nada: quem concede é a membership, verificada a cada requisição.

<p align="center">
  <a href="diagrams/rendered/37-global-identity.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/37-global-identity.dark.svg">
      <img src="diagrams/rendered/37-global-identity.light.svg" width="720" alt="Uma pessoa sintética, várias organizações. O login do BFF registra uma identidade global por emissor e sujeito. Ela é OWNER da Empresa A, MANAGER da B e MEMBER da C, foi removida da D e é membro da E, que está suspensa. A listagem das organizações da pessoa usa a função de lookup restrita numa única consulta e devolve A, B, C e E com nome, slug, status e papel; D não aparece. Cada requisição nomeia a organização na rota e o resolvedor de tenant a autoriza de novo: A, B e C entregam o papel, D responde 404, E responde 403. Duas abas em organizações diferentes são requisições independentes, sem escolha guardada no servidor.">
    </picture>
  </a>
</p>

Hoje existem a tabela de identidades, o registro idempotente (uma identidade por pessoa, mesmo com
logins simultâneos) e a recusa de emissores não configurados. A aplicação só pode **inserir**
identidades: não lista nem lê a tabela, e descobre o identificador de uma pessoa por uma função
estreita do banco. O login do BFF faz a chamada no primeiro acesso, antes de a sessão existir:
se o registro falhar, não há sessão.

As memberships também já existem como dado: uma linha por organização e pessoa, chave
`(tenant_id, identity_id)`, papel `OWNER`, `ADMIN`, `MANAGER`, `MEMBER` ou `VIEWER` e estado
`ACTIVE` ou `REVOKED`. O papel em uma organização não vale em outra, e membership revogada não
concede nada. A tabela é isolada por Row-Level Security como qualquer tabela de negócio: a
transação de uma organização vê só as memberships dela. A administração de membros (troca de
papel e remoção, com a proteção do último OWNER) é a seção [A equipe](#a-equipe-administrar-membros-sem-perder-o-dono).

A organização é o próprio tenant, identificada pelo mesmo `TenantId` que o isolamento usa, com
nome, slug único e estado. A pessoa lista as suas organizações com o papel em cada uma
(`GET /app/api/v1/organizations`, uma consulta por uma função restrita do banco; revogadas não
aparecem, suspensas aparecem com o estado) e abre uma delas pela rota, autorizada de novo a cada
requisição: não existe "organização atual" guardada no servidor, então duas abas em empresas
diferentes não interferem. Só o OWNER altera o nome, com `ETag`/`If-Match` para que duas pessoas
nunca sobrescrevam uma à outra; o slug não muda
([espaço de trabalho](ORGANIZATION_WORKSPACE.md)).

<p align="center">
  <a href="diagrams/rendered/38-organization-concepts.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/38-organization-concepts.dark.svg">
      <img src="diagrams/rendered/38-organization-concepts.light.svg" width="900" alt="Cinco conceitos separados, todos implementados: a identidade global, na tabela identities; a membership, na tabela memberships, com papel e estado; a organização, que é o tenant, na tabela tenants, isolada por Row-Level Security sobre o próprio identificador; a permissão, matriz papel por ação; e o plano, catálogo FREE e PRO com o período base FREE. A criação de organização pelo usuário liga tudo isso.">
    </picture>
  </a>
</p>

## O primeiro fluxo de negócio: criar a organização

Uma pessoa entra pelo login do BFF e cria a sua empresa com um único pedido. Numa transação, com um
identificador gerado no servidor, o Nexus grava o registro de idempotência, a organização, a pessoa
como OWNER, o plano FREE com o consumo zerado e o evento de auditoria. Falhou qualquer passo, nada
fica. Clique duplo, timeout ou resposta perdida devolvem a mesma organização; a mesma chave com outro
conteúdo é `409`. A partir daí, cada pedido chega à empresa pelo resolvedor de tenant, como OWNER.
Demonstrado em laboratório com Keycloak real e duas pessoas sintéticas (`scripts/onboarding-demo.sh`).

## Projetos dentro do limite do plano

Dentro da organização, OWNER, ADMIN e MANAGER criam projetos. Cada organização tem o seu limite de
projetos ativos, lido do catálogo de planos (FREE 5, PRO 50), e o limite vale mesmo com várias
pessoas criando ao mesmo tempo: a transação trava a linha de consumo da organização, decide o plano
vigente, reconfere o papel de quem cria, grava o projeto com o responsável e o evento de auditoria.
No limite, a resposta é `409 entitlements.quota_exceeded`; qualquer falha desfaz tudo, inclusive a
vaga. Vinte criações simultâneas para cinco vagas criam exatamente cinco. Demonstrado com Keycloak
real (`scripts/project-quota-demo.sh`): Empresa A preenche as cinco vagas e tem a sexta recusada,
Empresa B mantém a sua quota e não alcança A ([criação de projetos](PROJECTS.md)).

Depois de criados, cada pessoa encontra só os projetos que pode ler: a diretoria vê todos, o gestor e
a equipe veem aqueles em que estão atribuídos, e um projeto alheio responde como inexistente. Quem
edita parte da versão que leu (`ETag`); se alguém mudou antes, a edição recebe `412`, nada é
sobrescrito, e a pessoa relê e repete. Demonstrado com Keycloak real
(`scripts/project-workspace-demo.sh`, [consulta e alteração](PROJECT_ACCESS.md)).

São dois caminhos diferentes, de propósito. **Criar** uma organização é o único fluxo que abre um
contexto de organização sem membership prévia: o módulo `access` gera o identificador no servidor e
abre uma única transação para ele, sem aceitar identificador do cliente, de modo que não serve para
entrar em organização existente. **Usar** uma organização existente passa sempre pelo resolvedor:
membership ativa, organização ativa, papel, matriz de permissões e Row-Level Security (visão 36,
acima).

<p align="center">
  <a href="diagrams/rendered/39-organization-onboarding.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/39-organization-onboarding.dark.svg">
      <img src="diagrams/rendered/39-organization-onboarding.light.svg" width="560" alt="Do login à organização criada: login no BFF, POST com CSRF e Idempotency-Key, caso de uso, transação de uma organização nova com identificador gerado no servidor e, dentro dela, registro de idempotência, organização, OWNER, plano FREE e consumo, e auditoria por último. Chave repetida devolve a mesma resposta, falha desfaz tudo, e depois o acesso passa pelo resolvedor de tenant.">
    </picture>
  </a>
</p>

Para aprofundar: [provisionamento: contrato, transação, idempotência e concorrência](ORGANIZATION_PROVISIONING.md).

Antes de abrir uma transação, o sistema também precisa descobrir as memberships ativas da pessoa,
uma pergunta que atravessa empresas. A resposta vem de uma função estreita do banco,
`lookup.memberships_of_principal`, nunca de uma leitura aberta: devolve só organização, papel e
estado da organização das memberships ativas. Qualquer função nova, coluna a mais ou privilégio
fora do declarado reprova o build.
Aprofundar: [identidade global](GLOBAL_IDENTITY.md)
· [memberships](MEMBERSHIPS.md)
· [organização](ORGANIZATION.md)
· [lookup restrito](RESTRICTED_MEMBERSHIP_LOOKUP.md)

### Da requisição aos dados da organização

Uma requisição que nomeia uma organização (`/app/api/v1/organizations/{tenantId}/…`) traz só um
**pedido**. O resolvedor de tenant lê a pessoa da sessão do servidor, nunca de cabeçalho, query ou
corpo, e pergunta ao banco, numa única consulta, se ela tem membership ativa naquela organização
agora. Com membership ativa em organização ativa, entrega o contexto e o papel; o
`TenantTransactionRunner` liga a organização à transação e o RLS mostra só as linhas dela. Sem
vínculo, vínculo revogado, organização inexistente ou de outra empresa, a resposta é a mesma:
`404`. Membro de organização suspensa recebe `403` com código próprio; banco fora do ar, `503`,
nunca um acesso. Nada fica em cache: uma revogação vale na requisição seguinte.

Com o contexto em mãos, a **matriz de permissões** responde se o papel daquela pessoa, naquela
organização, permite a ação. É uma tabela única no código: 25 ações, cinco papéis, cada célula
escrita explicitamente, sem hierarquia de papéis. O OWNER contrata o plano e altera configurações;
o ADMIN administra membros que não são OWNER e lê a auditoria, sem nada financeiro; o MANAGER cuida
dos projetos a que está atribuído; o MEMBER atualiza só as tarefas pelas quais responde; o VIEWER
só lê. Quando a permissão depende do recurso, o caso de uso informa o que verificou no banco e a
matriz decide; sem esse fato, a resposta é negação. Recusa: `403`, com um texto que não cita papel
nem ação. [Matriz completa](AUTHORIZATION.md#2-matriz-implementada).

<p align="center">
  <a href="diagrams/rendered/36-restricted-membership-lookup.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/36-restricted-membership-lookup.dark.svg">
      <img src="diagrams/rendered/36-restricted-membership-lookup.light.svg" width="760" alt="Da requisição aos dados isolados da organização. A pessoa faz login; a sessão do BFF guarda emissor, sujeito e identidade. A requisição nomeia uma organização na rota, que é só um pedido. A borda HTTP lê a pessoa só da sessão e a organização só da rota. O TenantAccessResolver consulta as funções de lookup em uma consulta; sem vínculo, suspensa ou falha viram 404, 403 ou 503; com membership ativa, sai o contexto com o papel, e o TenantTransactionRunner liga a organização à transação, cujas policies de RLS mostram só as linhas dela. A matriz de permissões decide se o papel permite a ação; sem permissão, 403. Os casos de uso de negócio verificam os fatos do recurso e as invariantes.">
    </picture>
  </a>
</p>

Ampliar: [claro](diagrams/rendered/36-restricted-membership-lookup.light.svg) ·
[escuro](diagrams/rendered/36-restricted-membership-lookup.dark.svg) ·
[fonte](diagrams/source/36-restricted-membership-lookup.mmd) ·
aprofundar: [resolução do tenant: fluxo, respostas, consistência e desempenho](TENANT_ACCESS_RESOLUTION.md),
[autorização por papel: matriz, condições e alternativas](AUTHORIZATION.md)

## A equipe: administrar membros sem perder o dono

Com a organização criada, quem a administra monta a equipe: lista os membros (OWNER, ADMIN e
MANAGER veem papel, status e datas; o MEMBER vê só quem são os colegas; o VIEWER não lista), troca
papéis e remove pessoas, sempre pela matriz de permissões. O ADMIN administra quem não é OWNER e
nunca concede OWNER. A organização nunca fica sem OWNER: cada alteração trava, numa instrução e em
ordem fixa, as linhas dos OWNERs, de quem age e de quem é alterado, relê tudo sob o lock e grava a
mudança e a auditoria juntas. Duas pessoas tentando sair ao mesmo tempo resultam numa saída e numa
recusa `409`, provado com duas transações concorrentes no PostgreSQL. Quem é removido perde o
acesso na próxima requisição e mantém a identidade e as outras organizações. Demonstrado em
laboratório com Keycloak real (`scripts/member-administration-demo.sh`).

<p align="center">
  <a href="diagrams/rendered/40-member-administration.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/40-member-administration.dark.svg">
      <img src="diagrams/rendered/40-member-administration.light.svg" width="560" alt="Administração de membros: PATCH ou DELETE com sessão e CSRF; resolvedor de tenant; papéis que nunca administram recebem 403 antes do banco; na transação, lock ordenado dos OWNERs, do ator e do alvo; ator relido sob lock; matriz com o papel do alvo; regra do último OWNER; escrita e auditoria por último; operação concorrente espera e é recusada se não restaria OWNER; leituras paginadas separadas.">
    </picture>
  </a>
</p>

Detalhes, alternativas e evidências: [administração de membros](MEMBER_ADMINISTRATION.md).

## 5. Um erro, um formato

Qualquer falha, venha de um controller, de um filtro, do Spring Security ou do próprio container,
sai no mesmo documento `application/problem+json` (RFC 9457), com um `code` estável para quem
integra e um `correlationId` que também está no cabeçalho e nos logs. A resposta nunca traz stack
trace, SQL ou nome de classe.

Resposta real do ambiente local a uma chamada com token inválido (corpo formatado para leitura):

```bash
curl -i http://127.0.0.1:8080/api/v1/projects \
  -H 'Authorization: Bearer not-a-jwt' \
  -H 'X-Correlation-Id: demo-readme-0001'
```

```http
HTTP/1.1 401
X-Correlation-Id: demo-readme-0001
WWW-Authenticate: Bearer error="invalid_token"
Content-Type: application/problem+json

{
  "type": "/problems/unauthenticated",
  "title": "Authentication required",
  "status": 401,
  "detail": "The access token is malformed, expired or not valid for this API.",
  "instance": "/api/v1/projects",
  "code": "auth.invalid_token",
  "correlationId": "demo-readme-0001"
}
```

`/api/v1/projects` não é um endpoint (a leitura de projetos leva a organização na rota):
a requisição é recusada pela cadeia de segurança antes
de chegar a qualquer rota, que é exatamente o caso que o exemplo ilustra.

<p align="center">
  <a href="diagrams/rendered/33-http-error-contract.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/33-http-error-contract.dark.svg">
      <img src="diagrams/rendered/33-http-error-contract.light.svg" width="940" alt="Contrato de erros HTTP. Erros do Spring MVC, de filtros, da segurança e do container convergem: os três primeiros chegam ao GlobalProblemHandler, diretamente ou por pontes, e os do container ao ContainerErrorController. Ambos usam a ProblemDetailFactory e o ProblemLogger, que produzem o problema e a linha de log com o mesmo correlation id. As exceções de negócio dos use cases chegam ao mesmo handler. No fim, a ProblemRepresentation decide só o formato: application/problem+json para programas, ou uma página HTML para quem abriu o endereço no navegador.">
    </picture>
  </a>
</p>

Ampliar: [claro](diagrams/rendered/33-http-error-contract.light.svg) ·
[escuro](diagrams/rendered/33-http-error-contract.dark.svg) ·
[fonte](diagrams/source/33-http-error-contract.mmd) ·
aprofundar: [catálogo de erros](../api/ERROR_CATALOG.md)

## 6. O pipeline de CI

<details>
<summary>Ver o pipeline: oito jobs do workflow <code>CI</code> e as duas análises do <code>CodeQL</code></summary>

<p align="center">
  <a href="diagrams/rendered/27-ci-cd-pipeline.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/27-ci-cd-pipeline.dark.svg">
      <img src="diagrams/rendered/27-ci-cd-pipeline.light.svg" width="780" alt="Pipeline de CI. Gatilhos: pull request, push na main e disparo manual para os workflows CI e CodeQL; agendamento semanal adicional para o CodeQL. Jobs do CI: Naming gate, Backend build and tests, Frontend lint, tests and build, Secret scan com Gitleaks, Pre-push gate self-test, Dependency and configuration scan com Trivy, Infrastructure image scan de PostgreSQL e Keycloak, e Container image, vulnerability scan and smoke test, que depende dos jobs de backend e de frontend e roda também as jornadas de navegador com o Keycloak real. O CodeQL analisa Java e JavaScript. Não há deploy.">
    </picture>
  </a>
</p>

</details>

Ampliar: [claro](diagrams/rendered/27-ci-cd-pipeline.light.svg) ·
[escuro](diagrams/rendered/27-ci-cd-pipeline.dark.svg) ·
[fonte](diagrams/source/27-ci-cd-pipeline.mmd) ·
aprofundar: [estratégia de CI/CD](../operations/CI_CD_STRATEGY.md)

## Outras visões disponíveis

| Visão | O que responde | Abrir |
|---|---|---|
| C4: contexto do sistema | Quem usa o Nexus e de quais sistemas externos ele depende | [claro](diagrams/rendered/02-c4-system-context.light.svg) · [escuro](diagrams/rendered/02-c4-system-context.dark.svg) |
| C4: componentes | O que há dentro da aplicação: `bootstrap`, os módulos de negócio e `shared` | [claro](diagrams/rendered/04-c4-component.light.svg) · [escuro](diagrams/rendered/04-c4-component.dark.svg) |
| Camadas dentro de um módulo | Para onde as dependências podem apontar | [claro](diagrams/rendered/06-clean-architecture-layers.light.svg) · [escuro](diagrams/rendered/06-clean-architecture-layers.dark.svg) |
| Topologia de execução | O que o Compose sobe e com quais limites de memória | [claro](diagrams/rendered/28-deployment-topology.light.svg) · [escuro](diagrams/rendered/28-deployment-topology.dark.svg) |
| Estratégia de testes | Quais níveis de teste rodam hoje e quais estão planejados | [claro](diagrams/rendered/29-test-strategy.light.svg) · [escuro](diagrams/rendered/29-test-strategy.dark.svg) |
| Integração entre sistemas (M2M) | Como um sistema parceiro obtém token com scopes mínimos, como fica preso a uma organização e quais dados pode ler | [claro](diagrams/rendered/09-machine-to-machine-authentication.light.svg) · [escuro](diagrams/rendered/09-machine-to-machine-authentication.dark.svg) |
| Login com Keycloak, PKCE e BFF | Como a pessoa entra e por que o token nunca chega ao navegador | [claro](diagrams/rendered/08-browser-authentication-bff.light.svg) · [escuro](diagrams/rendered/08-browser-authentication-bff.dark.svg) |
| Modelo de dados implementado | Catorze das vinte e duas tabelas migradas: globais, raiz da organização e tenant-scoped, com chaves e relações | [claro](diagrams/rendered/17-entity-relationship.light.svg) · [escuro](diagrams/rendered/17-entity-relationship.dark.svg) |
| Cadeias de segurança HTTP | Como cada tipo de requisição é respondido | [claro](diagrams/rendered/31-http-security-chains.light.svg) · [escuro](diagrams/rendered/31-http-security-chains.dark.svg) |
| Roles e privilégios do banco | Quem conecta com qual role e o que cada uma pode | [claro](diagrams/rendered/32-database-roles-and-privileges.light.svg) · [escuro](diagrams/rendered/32-database-roles-and-privileges.dark.svg) |
