# Resolução do tenant: da organização pedida ao contexto autorizado

> **English summary.** `ISO-06` turns the organization named by a request into a tenant context,
> or refuses it. The organization in the route is only a request. The `TenantAccessResolver`
> (contract in the shared kernel, sole implementation in `access`) asks the `organizations`
> module, in one SQL statement over the two restricted lookup functions of ADR-013, whether the
> authenticated person holds an active membership in that organization right now. Active
> membership in an active organization yields a `TenantAccess`: the `TenantContext` and the role.
> No membership, a revoked one, an unknown organization or somebody else's all answer the same
> `404 tenant.not_found`; an active member of a suspended organization gets `403
> tenant.suspended`; an unreachable database is `503`, never an access decision. The HTTP edge
> reads the person only from the server-side session and the organization only from the route.
> An integration token on a route made for people is refused with
> `403 tenant.service_principal_not_linked`; integration routes resolve the organization through the
> client's own link (`IAM-05`), and without an active link answer `404 tenant.not_found`.
> Nothing is cached or kept on the thread; a revocation takes effect on the next request.

**Estado:** implementado, testado e **integrado** na `main` (PR 38, `12f28b6`; CI e CodeQL verdes);
aceito pelo responsável em 2026-12-22. Toda rota de organização feita para pessoas passa pelo
resolvedor desde o `ORG-03`. A prova HTTP desta entrega usa uma rota que existe só no contexto de
teste; a das rotas reais está na [evidência de autorização](../security/AUTHORIZATION_EVIDENCE.md).

<p align="center">
  <a href="diagrams/rendered/36-restricted-membership-lookup.light.svg">
    <picture>
      <source media="(prefers-color-scheme: dark)" srcset="diagrams/rendered/36-restricted-membership-lookup.dark.svg">
      <img src="diagrams/rendered/36-restricted-membership-lookup.light.svg" width="760" alt="Da requisição aos dados isolados da organização. A pessoa faz login; a sessão do BFF guarda emissor, sujeito e identidade. A requisição nomeia uma organização na rota, que é só um pedido. A borda HTTP lê a pessoa só da sessão e a organização só da rota. O TenantAccessResolver consulta as funções de lookup em uma consulta; sem vínculo, suspensa ou falha viram 404, 403 ou 503; com membership ativa, sai o contexto com o papel, e o TenantTransactionRunner liga a organização à transação, cujas policies de RLS mostram só as linhas dela. Entre os dois, a matriz de permissões decide se o papel permite a ação.">
    </picture>
  </a>
</p>

Fonte e variantes: [índice dos diagramas](diagrams/README.md), visão 36.

## 1. Quatro perguntas, quatro componentes

| Pergunta | Componente | Estado |
|---|---|---|
| Quem é esta pessoa? | Login do BFF: token validado, identidade registrada, sessão no servidor | Implementado (`IAM-02`, `IAM-04`) |
| Ela pode atuar nesta organização, e com que papel? | **`TenantAccessResolver`** | **Implementado** (`ISO-06`, este documento) |
| Este papel permite esta ação? | Matriz de permissões de `access` | Implementado (`ACC-01`, [autorização por papel](AUTHORIZATION.md)) |
| Que linhas esta transação enxerga? | `TenantTransactionRunner` + Row-Level Security | Implementado (`ISO-01`, `ISO-02`) |

O resolvedor responde só à segunda pergunta. Ter um `TenantAccess` prova que a pessoa é membro
ativo de uma organização ativa; não prova que a ação é permitida, e o banco continua isolando cada
transação por conta própria.

## 2. Fluxo

1. **Autenticação (já existia).** O login do BFF valida o ID token e registra a identidade. A
   sessão do servidor guarda `AuthenticatedBrowserUser`: emissor e sujeito do token validado e o
   `IdentityId`.
2. **Pedido.** Uma rota tenant-scoped tem a variável `{tenantId}`, e o handler declara um
   parâmetro `TenantAccess`. O `TenantAccessArgumentResolver` (borda HTTP, `access`) lê a pessoa
   **só** da sessão e a organização **só** da rota; cabeçalhos como `X-Tenant-ID`, query, corpo e
   claims enviados na requisição nunca são lidos. Identificador fora da forma canônica de UUID v4:
   `400 tenant.invalid_identifier`, antes de qualquer consulta.
3. **Consulta.** O `DefaultTenantAccessResolver` chama `FindActiveMembershipUseCase`, publicado
   por `organizations`, dono das memberships. O adapter `JdbcActiveMembershipLookup` executa
   **uma** instrução:
   ```sql
   select lookup.identity_of_principal(:issuer, :subject) as identity_id,
          m.tenant_id, m.role, m.tenant_status
     from lookup.memberships_of_principal(:issuer, :subject) as m
    where m.tenant_id = :tenantId
   ```
   Identidade e membership vêm do mesmo snapshot. As funções são as do ADR-013: só devolvem dados
   da pessoa nomeada, e só memberships `ACTIVE`.
4. **Decisão**, nesta ordem:
   - nenhuma linha: `404 tenant.not_found`;
   - identidade gravada diferente da identidade da sessão: erro inesperado (`500`), nada é
     concedido (sessão e banco divergem, por exemplo sessão anterior a uma restauração);
   - organização `SUSPENDED`: `403 tenant.suspended` (`GOV-15`);
   - caso contrário: `TenantAccess(TenantContext(tenant da rota, identidade da sessão), papel)`.
5. **Operação.** O use case de cada capacidade consulta a matriz pelo `PermissionGuard` (`ACC-01`) e abre a
   transação pelo `TenantTransactionRunner`, que executa `set_config('app.tenant_id', ?, true)`
   antes de qualquer SQL. As policies de RLS limitam cada instrução à organização.
6. **Fim.** O `TenantAccess` é um valor da invocação: não fica na sessão, em cache, em bean de
   escopo de requisição nem em `ThreadLocal`. O parâmetro do banco morre com a transação.

## 3. Mapa de respostas

| Situação | Resposta | `code` |
|---|---|---|
| Sem sessão | `401` | `auth.authentication_required` |
| Identificador malformado na rota | `400` | `tenant.invalid_identifier` |
| Sem membership, revogada, organização inexistente ou de terceiros | `404` | `tenant.not_found` (um só `detail`, constante) |
| Membro ativo de organização suspensa | `403` | `tenant.suspended` |
| Token de integração numa rota feita para pessoas | `403` | `tenant.service_principal_not_linked` |
| Token de integração numa rota de integração, sem vínculo ativo com a organização | `404` | `tenant.not_found` ([ADR-016](../adr/ADR-016-service-principal-links.md)) |
| Token de integração sem o scope da rota | `403` (cadeia de segurança) | `auth.access_denied` com `insufficient_scope` |
| Banco indisponível | `503` | `platform.dependency_unavailable` |
| Rota tenant-scoped sem `{tenantId}` (defeito) | `500` | `platform.internal_error` |

Ninguém além de um membro ativo descobre que uma organização está suspensa: a função só devolve
memberships ativas, então um não membro recebe `404`. O `404` nunca repete o identificador pedido.

## 4. Fronteiras entre módulos

| Elemento | Onde | Por quê |
|---|---|---|
| `TenantAccessResolver`, `TenantNotFoundException`, `TenantSuspendedException` | `shared.application.usecase` | Contrato que controllers e use cases de qualquer módulo chamam; inbound adapters só podem chamar use cases |
| `AuthenticatedIdentity`, `TenantAccess` | `shared.application.dto` | Valores trocados com o contrato |
| `TenantRole` | `shared.domain.tenant` | A matriz do `ACC-01` é domínio de `access` e só pode depender de domínio |
| `DefaultTenantAccessResolver` | `access.application.usecase` | Única implementação; único lugar que constrói o `TenantContext` de alguém que já é membro. As exceções são contratos próprios de `access`: criar uma organização, aceitar um convite e o trabalho da própria plataforma ([contexto de tenant](TENANT_TRANSACTION_CONTEXT.md), seção 4) |
| `TenantAccessArgumentResolver` | `access.adapter.inbound.web` | Borda HTTP; conhece a sessão do BFF e o token de integração |
| `FindActiveMembershipUseCase`, `ActiveMembershipLookup`, `JdbcActiveMembershipLookup` | `organizations` | Dono das memberships e do lookup restrito |

Regras ArchUnit que sustentam isso no build: só `access` cria `TenantContext` (já existia); só
`access` cria `AuthenticatedIdentity` (nova: emissor e sujeito são os argumentos do lookup, que não
sabe quem chama); nenhum módulo além do `bootstrap` depende de `access` (nova, prevista no
ADR-005). Cada regra tem uma fixture que a viola, para provar que ela detecta o que promete.

**Decisão de desenho.** O ARCHITECTURE previa uma porta de saída em `access` com um adapter
delegando ao use case de `organizations`. O use case publicado já é uma interface, mockável e
estável, do módulo dono; uma porta a mais só repassaria a chamada. `access` depende dele
diretamente, e o ciclo é impedido pelo grafo de módulos verificado no build.

## 5. Consistência e concorrência

- **Leitura no instante da requisição.** Cada resolução lê o estado confirmado naquele momento. Uma
  revogação ou suspensão confirmada antes da requisição vale para ela (provado nos testes de banco
  e HTTP, na mesma sessão).
- **Janela conhecida.** Uma revogação confirmada **depois** da resolução, enquanto a operação ainda
  roda, não a interrompe: a janela dura uma requisição. Não está eliminada e não é afirmado o
  contrário. Operações sensíveis (troca de papel, pagamentos) devem reler a membership dentro da
  própria transação de tenant, onde a runtime já pode ler `memberships` da organização pela RLS;
  isso fica com cada capacidade.
- **Sem estado compartilhado.** O resolvedor não guarda nada entre chamadas. Testes com quatro
  pedidos simultâneos de pessoas e organizações diferentes, repetidos, em pool real e por HTTP,
  não mostram mistura.
- **Mesma conexão.** Num pool de uma só conexão, A → B → A e a alternância entre pessoas não deixam
  tenant nem identidade para a operação seguinte; uma recusa e uma operação desfeita também não.

## 6. Desempenho

Uma instrução por resolução, sem N+1, qualquer que seja o número de organizações da pessoa.
Laboratório em 2026-12-22, PostgreSQL 17.12 local, dados sintéticos (2.000 organizações, 5.000
identidades, ~20.000 memberships), tudo numa transação desfeita ao final:

| Medida | Resultado |
|---|---|
| Plano do corpo da função para uma pessoa com 50 organizações | `identities_issuer_subject_key`, `memberships_identity_id_idx` e `tenants_pkey`; 161 buffers em cache; 0,17 ms |
| Instrução do adapter como `nexus_app`, 200 vezes, pessoa com 50 organizações | 0,41 ms por resolução no servidor |
| O mesmo, pessoa com 4 organizações | 0,29 ms por resolução |

O custo cresce com o número de memberships **da pessoa** (a função devolve todas e o filtro por
organização é aplicado no resultado), não com o tamanho da base. Uma função que já filtrasse pela
organização tornaria o custo constante; com os números acima, ela não se justifica agora. Cada
requisição tenant-scoped usa duas vezes o pool (a consulta, depois a transação), por pouco tempo; o
efeito sob saturação do pool não foi medido. Laboratório, não produção.

Observabilidade: nenhuma métrica nova. As recusas passam pelo registro já existente dos problemas
HTTP (`code` e `correlationId`); nenhum identificador de tenant, sujeito ou pessoa vira rótulo.

## 7. Evidências

| Evidência | Onde |
|---|---|
| 11 testes da decisão, com o armazenamento em memória | `DefaultTenantAccessResolverTest` |
| 7 testes da borda HTTP: origem de cada entrada, cabeçalho e query ignorados, token de integração, falta de sessão, identificador malformado, rota sem variável | `TenantAccessArgumentResolverTest` |
| 6 testes do use case de `organizations` e 1 de paridade dos papéis | `DefaultFindActiveMembershipUseCaseTest`, `MembershipRoleParityTest` |
| 15 testes em PostgreSQL real com o cenário A, B, C, D e suspensa: papéis, revogação, suspensão e reativação na resolução seguinte, todas as ausências iguais, emissor diferente, identidade divergente, A → B → A numa conexão, alternância de pessoas, recusa e rollback seguidos de operação legítima, concorrência, banco inacessível | `TenantAccessResolutionIntegrationTest` |
| 15 testes HTTP com login real: tudo acima pela rede, Problem Details, CSRF, superfícies separadas, token de integração, `503` e recuperação, rota mal declarada, concorrência | `TenantAccessHttpIntegrationTest` |
| 2 regras ArchUnit novas, cada uma com fixture que a viola | `ArchitectureRules`, `ArchitectureRulesDetectionTest` |
| Mutações: 10 de 10 reprovadas | Registro no checklist |

## 8. Alternativas consideradas

| Alternativa | Por que não |
|---|---|
| Ler o tenant de `X-Tenant-ID`, claim ou sessão "organização selecionada" | Dado do cliente não é prova; a regra do projeto proíbe |
| Guardar as memberships na sessão no login | Revogação só valeria no próximo login |
| Cache (Redis ou memória) da membership | Autorização não pode depender de cache (regra do projeto); sem medida que justifique |
| `ThreadLocal` com o tenant atual | Vaza entre requisições e threads; proibido pela guideline |
| Duas consultas (identidade, depois memberships) | Dois round trips e dois snapshots |
| Nova função `membership_of_principal_in(tenant)` | Custo constante, mas nova superfície no schema `lookup`, novo changeset e nova declaração, para ganhar décimos de milissegundo |
| Papel dentro do `TenantContext` | O contexto é lido também pela persistência; o papel é entrada de autorização e viaja ao lado, em `TenantAccess` |
| `404` também para organização suspensa | Descartado na `GOV-15`: o membro precisa saber por que não consegue trabalhar |

## 9. O que quebra se alguém mudar

| Mudança | Consequência | O que detecta |
|---|---|---|
| Ler o tenant de outro lugar que não a rota | Acesso dirigido pelo cliente | `TenantAccessArgumentResolverTest`, teste HTTP de manipulação, mutação |
| Construir `AuthenticatedIdentity` fora de `access` | Consulta das memberships de qualquer pessoa | Regra ArchUnit nova |
| Tirar o filtro por organização da consulta | Contexto de outra organização | Guarda do use case, testes de integração, mutação |
| Ignorar o estado da organização | Organização suspensa operando | Testes de suspensão (três níveis), mutação |
| Converter falha do banco em `404` ou em acesso | Indisponibilidade lida como perda de vínculo, ou acesso concedido | Testes de banco inacessível (`503`) |
| Cachear a decisão | Revogação ignorada | Testes de revogação na resolução seguinte |

## 10. Fora do `ISO-06`

Entregues depois, cada um com o seu documento: a matriz de permissões (`ACC-01`,
[autorização por papel](AUTHORIZATION.md)), a administração de membros (`ACC-02`), o vínculo do
service principal com a organização (`IAM-05`), o provisionamento (`ORG-02`), a listagem das
organizações da pessoa (`ORG-03`) e o runbook de
[problemas de autorização](../operations/runbooks/authorization-problems.md).
