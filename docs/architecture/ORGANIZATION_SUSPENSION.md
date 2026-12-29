# Suspensão e reativação de organizações (`ORG-04`)

> **English summary.** A registered platform operator suspends or reactivates an organization
> through a runbook, connected with their own PostgreSQL login, by calling the versioned procedure
> `public.change_organization_status` (`GOV-35`). The procedure identifies the operator by that
> login (`session_user`), never by an argument, and runs with the narrow privileges of
> `nexus_lifecycle`: state, history row and audit event in one transaction, or nothing. No
> superuser is needed for routine operations. The application gains no privilege and no route. While suspended, every business
> operation of people and integrations answers `403 tenant.suspended`; nothing is deleted, no
> membership is touched, the PRO period keeps running, and the reactivation gives back exactly the
> access each person had.

**Estado:** integrado (PR 84) com a decisão `GOV-21`; privilégio do operador (`GOV-35`, alternativa B
aprovada em 2026-12-26) integrado (PR 86). Os sete motivos foram aprovados pelo
responsável em 2026-12-26 (seção 3.1). `ORG-04` aceito na mesma data.

## 1. Decisão `GOV-21`

| Ponto | Decisão |
|---|---|
| O que bloqueia | Toda operação de negócio, de pessoas e de integrações (M2M), leitura ou escrita |
| O que continua visível | A organização na lista "minhas organizações" de cada membro, com `status` `SUSPENDED` (`ORG-03`) |
| Quem suspende e reativa | Somente um operador da plataforma cadastrado, por runbook controlado e testado; nenhuma rota HTTP administrativa no P0 |
| Como o operador é identificado (`GOV-35`) | Pelo login individual do PostgreSQL com que conecta (`session_user`), membro de `nexus_platform_operator`; nunca por um argumento. O administrador só cadastra e desativa operadores |
| Vigência do PRO | Continua correndo pelo calendário durante a suspensão |
| Dados | Nada é apagado; nenhuma membership é removida ou alterada |
| Reativação | Não concede permissão revogada: cada pessoa volta com o acesso que tinha |
| Auditoria | Obrigatória, na mesma transação da mudança |

## 2. Fluxo

```mermaid
sequenceDiagram
    autonumber
    participant O as Operador (psql, login próprio)
    participant F as change_organization_status (nexus_lifecycle)
    participant DB as PostgreSQL
    participant App as Aplicação
    O->>F: organização, alvo, motivo, referência
    F->>DB: operador ativo com db_login = session_user? (FOR SHARE)
    F->>DB: app.tenant_id = organização (local à transação)
    F->>DB: SELECT tenants ... FOR NO KEY UPDATE
    F->>F: transição válida? motivo da direção?
    F->>DB: UPDATE tenants (status, suspended_at, motivo, version + 1)
    F->>DB: INSERT organization_status_changes
    F->>DB: INSERT audit_events (autor PLATFORM_OPERATOR, correlation_id = referência)
    F-->>O: organização, status, versão, instante
    Note over F,DB: Uma transação: qualquer falha desfaz tudo
    App->>DB: próxima requisição: lookup da membership devolve SUSPENDED
    App-->>App: 403 tenant.suspended
```

## 3. Modelo de dados (migrações `organizations/organization-suspension.sql` e `organizations/organization-lifecycle-operators.sql`)

| Objeto | O que guarda | Privilégios |
|---|---|---|
| `platform_operators` (global) | Identificador, `handle` e `db_login` (login do PostgreSQL, único) de cada operador; `ACTIVE` ou `DISABLED` | Nenhum para a runtime. Escrita só pelo administrador; leitura por `nexus_lifecycle`, que só consegue travar a linha do próprio operador da sessão e não altera nenhuma |
| `tenants.suspended_at`, `tenants.suspension_reason` | A suspensão atual; uma regra liga cada coluna ao status: as duas com `SUSPENDED`, nenhuma com `ACTIVE` | Leitura pela runtime (já tinha `SELECT`); nenhuma escrita |
| `organization_status_changes` | Histórico só de inserção: de, para, motivo, operador, referência, instante | Nenhum para a runtime; RLS forçada com a política canônica; triggers recusam `UPDATE`, `DELETE` e `TRUNCATE` de qualquer role, como na trilha de auditoria |
| `audit_events.actor_kind` | `IDENTITY` (ação de uma pessoa), `PLATFORM_OPERATOR` (ciclo de vida) ou `SYSTEM` (a plataforma, sem ninguém por trás; `PAY-04`) | Leitura pela runtime; escrita só pelo procedimento: a coluna não está no `INSERT` da runtime. `SYSTEM` é marcado pelo banco quando o evento não tem identidade; um operador sem identificador é recusado |
| `audit_events` | `organization.suspended` e `organization.reactivated`, autor `PLATFORM_OPERATOR` | Inserido pelo procedimento. A consulta da trilha (`AUD-03`) mostra `actor.kind = PLATFORM_OPERATOR` sem identificador nem nome: o identificador do operador não é exposto à organização e fica no histórico, de uso da equipe de operação |
| `change_organization_status(tenant, alvo, motivo, referência)` | O procedimento atômico | `SECURITY DEFINER`, dona `nexus_lifecycle`, `search_path` fixo; `EXECUTE` só para `nexus_platform_operator` |
| `organization_lifecycle_status(tenant)`, `organization_lifecycle_history(tenant)` | Consultas de rotina do operador: estado atual e histórico | Mesma dona, mesmas regras de identidade e de `EXECUTE` |
| `nexus_lifecycle` (role, sem login) | Dona das funções | Por coluna: estado de `tenants`, histórico, `INSERT` em `audit_events`, leitura de `platform_operators`; cada política presa a `app.tenant_id`, que a função fixa antes de tocar em qualquer coisa |
| `nexus_platform_operator` (role, sem login) | Grupo dos operadores | Só `EXECUTE` nas três funções e `USAGE` no schema; nenhuma tabela |

### 3.1 Motivos (conjunto fechado, aprovado em 2026-12-26)

Um código fechado por direção, para que relatório e auditoria possam contar e comparar; a
justificativa por extenso fica no sistema de chamados, ligada pela referência. Nenhum motivo carrega
texto livre ou dado pessoal.

| Direção | Motivo | Quando se aplica | Por que existe |
|---|---|---|---|
| Suspensão | `TERMS_VIOLATION` | Uso que viola os termos de serviço (abuso, uso proibido, revenda não autorizada) | Causa contratual mais comum de bloqueio em SaaS B2B; separada de incidente porque a resposta é comercial e jurídica, não técnica |
| Suspensão | `SECURITY_INCIDENT` | Conta da organização comprometida ou usada em ataque, e o bloqueio contém o dano | Distingue a contenção técnica, que costuma ser curta e reversível, de uma sanção; o relatório de incidentes conta estes casos |
| Suspensão | `LEGAL_REQUEST` | Ordem judicial ou de autoridade competente | Exige tratamento e retenção próprios; precisa ser contável separadamente para prestação de contas |
| Suspensão | `CUSTOMER_REQUEST` | O próprio cliente pede a pausa (encerramento em andamento, investigação interna) | Suspensão sem culpa do cliente; não deve ser lida como sanção em nenhum relatório |
| Reativação | `ISSUE_RESOLVED` | A causa da suspensão foi resolvida (violação sanada, incidente contido, ordem revogada) | Fechamento normal do ciclo; liga a reativação à causa pela referência |
| Reativação | `CUSTOMER_REQUEST` | O cliente pede a volta, depois de uma pausa pedida por ele | Simétrico à suspensão a pedido |
| Reativação | `SUSPENDED_IN_ERROR` | A suspensão não deveria ter acontecido | Torna erros operacionais visíveis e contáveis, em vez de escondê-los como "resolvido" |
| Somente upgrade | `UNRECORDED` | Organização já suspensa por SQL antes desta migração | Permite aplicar a regra de consistência a dados antigos; o procedimento nunca o grava e ele não é aceito em mudança nova |

Fora do conjunto, por decisão: inadimplência e chargeback (`GOV-15`, ADR-012 suspendem a
**assinatura** PRO, não a organização) e encerramento de conta (exclusão de dados é outro processo,
fora do P0).

## 4. Concorrência e requisições em andamento

- O procedimento trava a linha do operador (`FOR SHARE`, no registro global de operadores, que
  nenhuma transação de negócio trava) e a linha de `tenants`, a última da ordem global do ADR-006:
  não pode formar ciclo com o trabalho de negócio. A desativação de um operador espera a mudança que
  ele já tinha começado; uma mudança que comece depois da desativação é recusada. O modo é `FOR NO KEY UPDATE`: o identificador
  nunca muda, então basta serializar com quem atualiza a linha; as inserções de negócio, cujas chaves
  estrangeiras tomam `FOR KEY SHARE`, não esperam pela suspensão.
- A suspensão vale para toda requisição cujo acesso é resolvido depois do commit dela. Uma requisição
  que já tinha passado pela resolução pode terminar; cada instrução dela está limitada a 8 s
  (`R-17`). A alteração das configurações da organização, que trava a mesma linha, é serializada com
  a suspensão.
- Criações de projeto em corrida com a suspensão terminam como criação, limite do plano ou suspensão,
  e o contador de uso continua igual aos projetos ativos (prova abaixo).

## 5. Provas

| Prova | Onde | Resultado |
|---|---|---|
| Procedimento no PostgreSQL real, blocos do runbook executados literalmente, cada operador com o próprio login | `OrganizationSuspensionIntegrationTest` (14) | `ACTIVE`→`SUSPENDED`→`ACTIVE` com histórico e auditoria (autor `PLATFORM_OPERATOR`, o operador da sessão); membro do grupo sem registro, registro desativado e login desativado pelo runbook não agem; o administrador com `SET ROLE` para o papel de um operador continua sendo ele mesmo (`session_user`) e é recusado; o operador não lê nem altera tabela nenhuma e não cria objeto temporário; dois operadores ao mesmo tempo serializam (o segundo recebe `NXO03`); a desativação espera a mudança em andamento; repetição, organização inexistente, motivo errado, alvo inválido e referência inválida não mudam nada; histórico não aceita `UPDATE`, `DELETE` nem `TRUNCATE`, nem do administrador; organização ativa não aceita data ou motivo de suspensão; falha na auditoria desfaz tudo; nenhum outro dado muda; runtime sem nenhum poder; outra organização intacta; serialização com quem trava a linha |
| Efeito em HTTP | `OrganizationSuspensionHttpIntegrationTest` (5) | Sessões abertas antes e integração recebem `403 tenant.suspended` em 16 operações; organização listada como `SUSPENDED`; nada gravado; B intacta; convite só aceito depois da reativação; reativação devolve o mesmo acesso e mantém fora a membership revogada; o OWNER vê na trilha as duas mudanças feitas pela operação, sem o identificador do operador; PRO vencido durante a suspensão volta no FREE; corrida de criações com a suspensão mantém a quota consistente |
| Suíte de autorização | `AuthorizationBoundaryHttpIntegrationTest` | A organização suspensa da suíte é suspensa pelo procedimento real |
| Privilégios exatos | `LifecycleAccessCatalogIntegrationTest` (4), `EffectivePrivilegeInventoryIntegrationTest`, `TenantIsolationCatalog`, `GlobalTableCatalog` | `nexus_lifecycle` tem exatamente os privilégios e as políticas declarados, nos dois sentidos; as duas roles sem login nem `BYPASSRLS`; as funções `SECURITY DEFINER`, com `search_path` fixo, `EXECUTE` só para operadores (nem `PUBLIC`, nem runtime, nem lookup, nem migrations) |
| Mutações | Quatro, cada uma revertida | Operador por `current_user`, sem trava na linha do operador, `EXECUTE` para a runtime: reprovadas. Sem o filtro por login: equivalente, porque a política de trava só alcança a linha do próprio login; sem as duas barreiras: reprovada |
| Recuperação | `recovery-lab.sh`, `verify-restored-database.sh` | Organização suspensa volta suspensa, com motivo, histórico e auditoria; no banco restaurado, um operador temporário (criado e desfeito numa transação) executa o procedimento, e a runtime não o executa |

## 6. Limites

- Sem notificação aos membros ou ao cliente no P0.
- O motivo é um código fechado; a justificativa por extenso fica no sistema de chamados, ligada pela
  referência.
- O operador é identificado pelo login do PostgreSQL, não por uma identidade do Keycloak; a força da
  autenticação (senha, certificado, rede) é a do acesso ao banco, configurada pela infraestrutura.
- Um superusuário pode trocar a própria `session_user` (`SET SESSION AUTHORIZATION`) e agir como um
  operador: o superusuário é, por definição, confiável no cluster; o procedimento protege contra
  todo o resto. Cadastro e desativação de operadores continuam exigindo o administrador, porque
  criar um login exige `CREATEROLE`.
- Depois de uma recuperação de backup, os logins dos operadores precisam ser recriados (roles são do
  cluster, fora do dump); o runbook descreve o passo.
