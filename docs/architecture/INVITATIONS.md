# Convites de colaboradores (`ACC-03`, `ACC-04`)

> **English summary.** Organization invitations, implemented after the decisions of 2026-12-23:
> seven-day validity (`GOV-28`), listing by OWNER and ADMIN (`GOV-29`) and, for the acceptance
> (`ACC-04`), the verified provider e-mail as the proof of the recipient (`GOV-30`). An OWNER or ADMIN invites an e-mail
> address with a role; the server generates a 256-bit token, stores only its SHA-256 hash, and
> returns the token once in the creation response (the P0 delivery is "shown once to the inviter",
> no e-mail is sent). An invitation never grants access: only its acceptance (`ACC-04`) creates
> a membership. The table is tenant-scoped under forced Row-Level Security; the runtime role cannot
> even read the hash. Expiry is derived from `expires_at` against an injected clock, without jobs;
> one pending invitation per address is enforced by a partial unique index; revocation and the
> lazy expiry are single guarded `UPDATE`s; the inviter is re-validated under the member
> administration lock. Creation and revocation are audited in the same transaction, never with
> the token, the hash or the address. Acceptance (`ACC-04`, section 11, ADR-017) lets the signed-in
> recipient, proved by the verified provider address, join with the invited role in one transaction
> with the consumption and the audit, while the inviter still holds the authority to grant it.

**Estado:** criação, listagem e revogação integradas (`ACC-03`, seção 10); aceite implementado
(`ACC-04`, seção 11). `GOV-28` (7 dias) e `GOV-29` (`INVITATION_LIST` para OWNER e ADMIN) decididos
em 2026-12-23. A `GOV-30` (direção A) está implementada no aceite. As seções 1 a 9 guardam o
desenho aprovado; onde a implementação diverge dele, a seção 10.1 diz como e por quê.

## 1. O que o contrato pede e o que falta decidir

| Origem | Requisito |
|---|---|
| FR-ACC-03 | Token criptograficamente seguro, só o hash armazenado, expiração, destinatário pretendido; token em claro devolvido **uma única vez** |
| FR-ACC-04, matriz (N1) | OWNER convida qualquer papel, inclusive OWNER (`GOV-25` C); ADMIN qualquer papel exceto OWNER; MANAGER, MEMBER e VIEWER não convidam |
| FR-ACC-07 | Revogação de convite pendente (OWNER; ADMIN exceto convite de OWNER) |
| FR-ACC-12 | Token nunca em log nem em auditoria |
| BP-API-03 | `POST /organizations/{tenantId}/invitations` responde `201` |
| Regras de domínio, seção 5 | Estados `PENDING`, `ACCEPTED`, `REVOKED`, `EXPIRED`; os três últimos terminais; `EXPIRED` derivado da data |
| Modelo relacional | `invitations` com chave `(tenant_id, id)`, `UNIQUE (token_hash)`, índice único parcial por endereço entre os pendentes, `invited_by` referenciando a membership |
| PRD, premissa A8 | No P0 o link é exibido uma vez a quem convida; **não há envio de e-mail** |

| Lacuna | Por que é material | Decisão |
|---|---|---|
| Prazo de validade | A regra de domínio propõe 7 dias, marcados "a confirmar" (D5) | `GOV-28` |
| Quem lista convites | A matriz tem `INVITATION_CREATE` e `INVITATION_REVOKE`, mas nenhuma ação de leitura; sem listar, só quem acabou de criar sabe o identificador a revogar | `GOV-29` |
| Prova do destinatário no aceite | O login pede só `openid`; o aplicativo não recebe nem guarda e-mail | `GOV-30` (para o `ACC-04`) |

## 2. Fluxo proposto

1. OWNER ou ADMIN chama `POST /app/api/v1/organizations/{tenantId}/invitations` com
   `{"email": "...", "role": "MEMBER"}` (sessão do BFF, CSRF).
2. O resolvedor estabelece a organização da rota e o papel do ator; a matriz decide
   `INVITATION_CREATE` com o papel pedido como fato (`GRANTED_ROLE_IS_NOT_OWNER` para ADMIN).
3. O endereço é normalizado e validado; o token é gerado **fora** da transação.
4. Numa transação da organização: a membership do ator é travada e relida pela mesma instrução da
   administração de membros (`ACC-02`), o que recusa um ator rebaixado ou removido depois da
   resolução; um convite pendente **vencido** para o mesmo endereço passa a `EXPIRED`; o convite
   novo é inserido; a auditoria `invitation.created` é inserida.
5. `201` com o identificador, endereço, papel, validade e o **token, uma única vez**, com
   `Cache-Control: no-store`.

Nada disso cria membership. O convite não aparece na lista de organizações do convidado e não
concede acesso algum até o aceite (`ACC-04`).

## 3. Token

| Aspecto | Escolha | Motivo |
|---|---|---|
| Geração | 32 bytes de `SecureRandom` (256 bits), Base64 URL sem preenchimento (43 caracteres) | Imprevisível e sem colisão prática; seguro em URL |
| Em repouso | `SHA-256` dos bytes, `bytea` de 32 bytes, `UNIQUE` | Token aleatório de alta entropia não precisa de hash lento (bcrypt/Argon2 servem a senhas de baixa entropia); o hash permite a busca exata do aceite |
| Leitura | A runtime **não** recebe `SELECT` da coluna do hash; só a futura função restrita do aceite a lê (ADR-013) | Nem uma consulta da aplicação, nem uma injeção de SQL, devolvem hashes |
| Exposição | Só no corpo da resposta de criação | Nunca em listagem, auditoria, log, métrica, mensagem de erro ou cabeçalho |
| Perda | Não recuperável (só existe o hash) | Revogar e convidar de novo |

**Entrega (premissa A8).** "Convite criado" e "convite disponibilizado" acontecem na mesma
resposta: quem convida recebe o token e o repassa por um canal próprio. Não há "entrega
simulada" nem "entrega real" nesta microtarefa, e nada será descrito como e-mail enviado. Se a
resposta se perder, o token se perde junto: o convite pendente bloqueia um segundo convite ao mesmo
endereço até ser revogado. Um envio por e-mail no futuro exigirá decisão própria (provedor,
transação separada da entrega, reenvio) e não pode depender de recuperar o token a partir do hash.

## 4. Modelo de dados proposto

```sql
create table public.invitations (
  tenant_id   uuid        not null references public.tenants (id),
  id          uuid        not null,                 -- UUID v4 gerado pela aplicação
  email       text        not null,                 -- normalizado; CHECK de formato e caixa baixa
  role        text        not null,                 -- CHECK dos cinco papéis
  token_hash  bytea       not null,                 -- CHECK octet_length = 32; UNIQUE
  status      text        not null default 'PENDING', -- CHECK dos quatro estados
  expires_at  timestamptz not null,
  invited_by  uuid        not null,                 -- FK (tenant_id, invited_by) → memberships
  accepted_by uuid,                                 -- só o ACC-04 preenche; FK identities
  created_at  timestamptz not null default now(),
  primary key (tenant_id, id)
);
-- um pendente por endereço e organização
create unique index ... on public.invitations (tenant_id, email) where status = 'PENDING';
-- listagem
create index ... on public.invitations (tenant_id, status, created_at, id);
```

- `ENABLE` e `FORCE ROW LEVEL SECURITY`, policy pela organização da transação (`USING` e
  `WITH CHECK`), como as demais tabelas de negócio.
- `nexus_app`: `SELECT` de todas as colunas **exceto** `token_hash`; `INSERT` das colunas de
  criação; `UPDATE (status)`. Sem `DELETE`. `accepted_by` só ganha privilégio no `ACC-04`.
- Trigger de transição: só `PENDING` muda, e só para `REVOKED`, `EXPIRED` ou `ACCEPTED`. Os estados
  terminais ficam protegidos pelo banco, não só pela aplicação.
- Divergência do modelo documentado: `token_hash` como `bytea` de 32 bytes, em vez de `text`.

## 5. Expiração e concorrência

- **Validade:** `expires_at = agora + prazo` (`GOV-28`), calculada pelo domínio com um `Clock`
  injetado; testes usam relógio fixo. O banco não decide expiração por `now()`.
- **Sem job:** um convite está vencido quando `expires_at <= agora`, avaliado em toda operação. A
  linha só vira `EXPIRED` quando alguém opera sobre ela (criação para o mesmo endereço, revogação,
  aceite); a listagem calcula o estado efetivo.
- **Duplicidade:** o índice único parcial é a garantia. Dois convites simultâneos para o mesmo
  endereço: um insere, o outro espera a confirmação do primeiro e recebe violação de unicidade,
  traduzida em `409 invitation.already_pending`. Não há "consultar e depois inserir".
- **Vencido bloqueando o índice:** antes de inserir, um `UPDATE ... SET status = 'EXPIRED' WHERE
  ... status = 'PENDING' AND expires_at <= :agora` libera o endereço na mesma transação.
- **Revogação:** a linha é lida com `FOR UPDATE` (o papel do convite é fato da matriz para o
  ADMIN); `PENDING` válido → `REVOKED`; vencido → `409`; terminal → `409`. Duas revogações
  simultâneas: a segunda espera, relê o estado terminal e recebe `409`.
- **Ator:** a revalidação usa o lock do `ACC-02`. Ordem global de locks: `memberships` →
  `invitations` → `tenants`.
- **Preparação do aceite:** o aceite (`ACC-04`) travará a mesma linha com `FOR UPDATE`; aceite e
  revogação simultâneos terão um vencedor.

## 6. Contratos HTTP propostos

| Rota | Quem | Sucesso |
|---|---|---|
| `POST /app/api/v1/organizations/{tenantId}/invitations` | `INVITATION_CREATE` (OWNER; ADMIN exceto OWNER) | `201` + `Location`, corpo com o token uma vez |
| `GET /app/api/v1/organizations/{tenantId}/invitations?limit=&cursor=` | `INVITATION_LIST` (OWNER e ADMIN, `GOV-29`) | `200 {items: [{id, email, role, status, invitedBy, createdAt, expiresAt}], nextCursor}`, sem token nem hash, estado efetivo, mais novos primeiro |
| `DELETE /app/api/v1/organizations/{tenantId}/invitations/{invitationId}` | `INVITATION_REVOKE` (OWNER; ADMIN exceto convite de OWNER) | `204` |

Sem consulta individual, reenvio ou edição: não há requisito que os peça.

| Erro | Quando | `code` |
|---|---|---|
| `400` | Endereço ou papel inválido; cursor que a API não emitiu | `invitation.invalid_email`, `organization.invalid_member_role`, `request.validation_failed`, `invitation.invalid_cursor` |
| `403` | Papel sem a ação; ADMIN com papel OWNER; organização suspensa; sem CSRF | `authorization.permission_denied`, `tenant.suspended`, `auth.csrf_rejected` |
| `404` | Organização sem membership ativa; convite inexistente, de outra organização ou com identificador que não é UUID | `tenant.not_found`, `invitation.not_found` |
| `409` | Já existe convite pendente para o endereço; revogar convite vencido ou terminal; papel do ator mudou durante a requisição | `invitation.already_pending`, `invitation.not_pending`, `organization.membership_changed_concurrently` |
| `503` | Banco indisponível ou espera de lock estourada; nada foi alterado | `platform.dependency_unavailable` |
| `500` | O banco não confirmou se a alteração foi gravada. Numa criação, o convite pode existir sem que ninguém tenha recebido o link | `platform.outcome_unknown` |

**Convidar quem já é membro.** O aplicativo não sabe o e-mail das pessoas (identidade por emissor
e sujeito, sem e-mail), então não consegue recusar na criação sem passar a guardar e-mails. O convite
é criado; o aceite (`ACC-04`) recusa com `409` se a pessoa já for membro ativo. Uma membership
revogada é reativada pelo aceite de um novo convite (modelo relacional, ponto 3).

## 7. Auditoria

`invitation.created` e `invitation.revoked`, recurso `invitation` com o identificador do convite,
ator e correlação, na transação da mudança; falha da auditoria desfaz tudo. Nunca token, hash ou
endereço: quem precisa do endereço consulta o convite, sob RLS e permissão.

## 8. Prova do destinatário (`GOV-30`, para o `ACC-04`)

O aceite precisa provar que a pessoa autenticada é a destinatária; possuir o token não basta
(FR-ACC-05). Hoje o aplicativo não recebe e-mail. Opções:

| Opção | Como | Riscos |
|---|---|---|
| **A. E-mail verificado do provedor** (recomendada) | Escopo dedicado e mínimo no realm, com `email` e `email_verified`; o aceite compara o endereço normalizado, exige `email_verified = true`, e não grava o e-mail na identidade | Novo dado pessoal no token do BFF; o login passa a recebê-lo em todo acesso, não só no aceite |
| B. Só a posse do token | Quem tem o link aceita | Contraria FR-ACC-05; link encaminhado concede acesso |
| C. Convite por identidade já existente | Quem convida escolhe uma conta | Exige buscar pessoas entre clientes; a runtime não pode ler identidades |

Casos da opção A: sem e-mail no token, ou não verificado → recusa com código próprio e mensagem
orientando a verificar o e-mail no provedor; e-mail alterado depois do aceite → sem efeito, a
membership é da identidade; duas identidades com o mesmo endereço → o realm não permite e-mails
duplicados por padrão, e um único emissor é aceito; normalização igual à do convite (sem espaços,
caixa baixa). O `ACC-03` grava o endereço já normalizado, compatível com qualquer uma das opções.

## 9. Desempenho e observabilidade

- Criação: um lock de memberships (o mesmo do `ACC-02`), um `UPDATE` por índice, um `INSERT`, uma
  auditoria. Listagem: pelo índice `(tenant_id, created_at, id)`, de trás para a frente, com cursor
  de chave (instante de criação e identificador). Medido na seção 10.3.
- Logs estruturados sem endereço nem token. Métricas futuras (`OBS`) por resultado
  (`created`, `revoked`, `already_pending`, `denied`), nunca por identificador, endereço ou token.
  Indicadores de produto (criados, aceitos, taxa e tempo até o aceite, vencidos, revogados, tempo
  até o primeiro colaborador ativo) dependem do `ACC-04` e não têm valor medido.

## 10. Implementação (2026-12-23)

Migration `organizations/invitations.sql`; domínio em `organizations.domain.invitation`
(`Invitation`, `InvitationEmail`, `InvitationToken`, `InvitationStatus`); casos de uso
`DefaultCreateInvitationUseCase`, `DefaultRevokeInvitationUseCase` e
`DefaultListInvitationsUseCase`; adaptador `JdbcInvitationRepository`; contrato `InvitationAPI`.
Ciclo de vida na [visão 42](diagrams/rendered/42-invitation-lifecycle.light.svg).

### 10.1 Onde a implementação difere do desenho, e por quê

| Ponto | Desenho | Implementado | Motivo |
|---|---|---|---|
| Instante de criação | `created_at default now()` | A aplicação grava `created_at` e `expires_at` a partir do mesmo instante do relógio injetado; o `CHECK invitations_validity_is_seven_days` fixa `expires_at = created_at + 168 horas` | Uma única fonte de tempo para criação, listagem e vencimento, inclusive nos testes com relógio controlado; o banco garante o prazo do `GOV-28` seja quem for que grave |
| Prazo no banco | — | `interval '168 hours'`, não `'7 days'` | Somar `'7 days'` a `timestamptz` soma dias de calendário no fuso da sessão e não dá 168 horas na troca de horário de verão |
| Precisão | — | O instante é truncado para microssegundos no domínio | É a precisão do PostgreSQL: o convite devolvido é igual ao relido |
| Índice da listagem | `(tenant_id, status, created_at, id)` | `(tenant_id, created_at, id)` | A listagem não filtra por status (mostra todos, com o estado efetivo); o índice serve à ordem e ao cursor |
| Lock do ator | Mesma instrução do `ACC-02` | Mesma instrução, com o próprio ator como alvo | Reuso da revalidação já provada. Custo conhecido: também trava as linhas de OWNER ativas, então convites e administração de membros da mesma organização se serializam; com o volume esperado de convites, aceitável, e sem risco de deadlock (ordem `memberships` → `invitations`) |
| Identificador inválido no `DELETE` | — | `404 invitation.not_found` | Mesmo resultado de um convite inexistente ou de outra organização: o caminho não revela nada |

Limite conhecido, registrado na migration: como a runtime escolhe `created_at`, uma runtime
comprometida poderia gravar um convite que começa no futuro e dura mais. Ela já poderia criar
convites quando quisesse, e o aceite (`ACC-04`) ainda exigirá o e-mail verificado da pessoa.

### 10.2 Garantias e provas

| Garantia | Prova |
|---|---|
| Só o hash é gravado; a runtime não lê o hash; nenhuma linha de convite ou auditoria contém o token | `InvitationsTableIntegrationTest.theRuntimeRoleCannotReadTheTokenHashOrChooseTheStatus`; `InvitationIntegrationTest.anOwnerInvitesWithEveryRoleAndOnlyTheHashOfTheTokenIsStored`; inventário de privilégios efetivos (`token_hash` só com `INSERT`) |
| Token com 256 bits, URL seguro, sem repetição em 10.000 | `InvitationTokenTest` |
| Matriz: OWNER convida qualquer papel; ADMIN todos menos OWNER; MANAGER, MEMBER e VIEWER nunca; listagem só OWNER e ADMIN; ADMIN vê e não revoga convite de OWNER | `RolePermissionMatrixTest`; `InvitationIntegrationTest` (cenários 1 a 3, 13, 14, 17); `InvitationHttpIntegrationTest.permissionsHoldThroughHttp` |
| Um pendente por endereço, também sob concorrência | Índice: `InvitationsTableIntegrationTest.theIndexDecidesBetweenTwoConcurrentInsertsOfTheSameAddress` (a segunda conexão espera e recebe `23505`); caso de uso: `twoConcurrentInvitationsToTheSameAddressEndInExactlyOne` |
| Pendente vencido libera o endereço na mesma transação | `anExpiredPendingInvitationIsReplacedInTheSameTransaction` (recusado 1 minuto antes do fim; aceito depois; o antigo vira `EXPIRED`) |
| Vence no instante exato | `InvitationTest.expiresAtTheExactInstantOfItsExpiry` |
| Estados terminais imutáveis, até para o superusuário | `onlyAPendingInvitationChangesAndOnlyToATerminalState` |
| Isolamento entre organizações (cenário 18 do mapa de isolamento) | `InvitationsTableIntegrationTest` (leitura, inserção, alteração, exclusão, sem contexto); `anInvitationOfAnotherOrganizationIsNotFound`; HTTP `aForeignUnknownOrMalformedInvitationIsNotFound` |
| Ator relido sob lock | `anInviterDemotedOrRemovedAfterTheResolutionIsRefused` |
| Auditoria na transação, sem token, hash ou endereço; falha da auditoria desfaz tudo | `creationIsAuditedWithoutTheTokenHashOrAddress`; `aFailingAuditLeavesNoInvitationAndNoRevocation` |
| Revogações concorrentes: um vencedor | `twoConcurrentRevocationsHaveOneWinner` |
| `201`, `Location`, `Cache-Control: no-store`, token só na criação, campos exatos | `InvitationHttpIntegrationTest.createdOnceWithTheTokenThenListedWithoutIt` |

**Mutações.** Dez defeitos injetados, um de cada vez; nove reprovados pelos testes:
liberação do vencido removida; revogação sem o papel do convite; MANAGER listando; vencimento um
instante atrasado; ator não relido; runtime lendo o hash; estados terminais mutáveis; duplicidade
sem tradução; resposta de criação com cache. O sobrevivente, **predicado `tenant_id` removido do
`SELECT ... FOR UPDATE`**, é equivalente por desenho: a policy RLS forçada continua escondendo o
convite de outra organização, e o predicado é a segunda linha de defesa, não a única.

### 10.3 Desempenho medido

`RuntimeQueryPlansIntegrationTest`, como a role de runtime, com 3.000 convites na organização
grande, cinco em cada uma de 298 médias e dois na pequena:

| Consulta | Plano | Linhas examinadas |
|---|---|---|
| Primeira página (51) | `Index Scan` em `invitations_listing` | 51 |
| Página depois do cursor | `Index Scan` em `invitations_listing` | 51 |
| Organização pequena | `Bitmap Index Scan` em `invitations_listing` | 2 |
| Liberação do endereço vencido | `Index Scan` em `invitations_one_pending_per_email` | 1 |

### 10.4 Fora do escopo

Aceite (`ACC-04`), e-mail real, reenvio, edição de convite, outbox e filas. O token chega à pessoa
pelo canal que quem convidou escolher (premissa A8), dentro do link de aceite (seção 13).

## 11. Aceite (`ACC-04`, 2026-12-23)

`POST /app/api/v1/invitations/accept` com `{"token": "..."}`, na cadeia do navegador (sessão e
CSRF); `200 {organizationId, role}`. Decisões, alternativas e consequências no
[ADR-017](../adr/ADR-017-invitation-acceptance.md); ciclo de vida na
[visão 42](diagrams/rendered/42-invitation-lifecycle.light.svg).

| Etapa | O que acontece | Recusa |
|---|---|---|
| Prova do destinatário | `email` e `email_verified` do ID token guardado na sessão (escopo `nexus-verified-email`); endereço normalizado | `403 invitation.recipient_unverified`, antes de olhar o token |
| Token | Forma de token (43 caracteres URL-safe), SHA-256 | Malformado ou desconhecido: `404 invitation.not_found` |
| Entrada no tenant | `TenantJoining` acha o convite pelo hash (`lookup.invitation_by_token_hash`) e abre uma transação no tenant dele | — |
| Destinatário | Endereço do convite igual ao verificado | `404 invitation.not_found` |
| Locks | Memberships (quem convidou, quem aceita, OWNERs), convite `FOR UPDATE`, organização `FOR SHARE` | — |
| Regras | Pendente e dentro da validade; organização ativa; quem convidou ainda pode conceder o papel; quem aceita não é membro ativo | `409 invitation.not_pending`, `403 tenant.suspended`, `409 invitation.inviter_not_authorized`, `409 invitation.already_member` |
| Escrita | Membership nova (ou revogada reativada) com o papel do convite; convite `ACCEPTED` com `accepted_by`; auditoria `invitation.accepted` | Qualquer falha desfaz tudo |

### 11.1 Casos de domínio decididos

| Caso | Comportamento | Fonte |
|---|---|---|
| Quem convidou foi removido ou perdeu a permissão de conceder o papel | Convite não pode ser aceito (`409`), nada gravado | ADR-017, regra aprovada em 2026-12-23 |
| Quem convidou mudou de papel e ainda pode conceder o papel convidado | Aceito, conforme a matriz | Idem |
| Convite de OWNER criado por OWNER rebaixado depois | Não pode ser aceito (ADMIN não concede OWNER) | Idem |
| Quem convidou perdeu e depois recuperou a autoridade | O convite foi revogado no momento da perda e continua revogado; é preciso um convite novo | `GOV-33` (seção 12) |
| Organização suspensa | `403 tenant.suspended`, nada muda | `GOV-15` |
| Já é membro ativo | `409`, convite segue pendente, papel intacto | Sequência de convite |
| Membership revogada | Volta só por um convite novo e válido, com o papel desse convite; o papel antigo não é recuperado | Modelo relacional, ponto 3 |
| Convite já consumido, depois de a pessoa ser removida | `409 invitation.not_pending`; a membership continua revogada | Uso único |
| E-mail alterado no provedor depois do aceite | Sem efeito: a membership é da identidade (emissor + sujeito) | `GOV-30` |
| Novo convite para o mesmo endereço | Só depois do vencimento ou da revogação do pendente (índice único); o aceite e a reemissão concorrentes terminam numa ordem válida | `ACC-03` |
| Aceite repetido | `409 invitation.not_pending`; a organização já está na lista da pessoa | Sequência de convite |

### 11.2 Provas

`InvitationAcceptanceIntegrationTest` (16), `InvitationAcceptanceConcurrencyIntegrationTest` (8, pool
de 24 conexões só nessa classe: 20 aceites simultâneos com um vencedor, aceite contra revogação,
contra reemissão, contra suspensão, contra o rebaixamento e contra a remoção de quem convidou,
com a espera observada em `pg_stat_activity`, e dez organizações em paralelo),
`InvitationAcceptanceHttpIntegrationTest` (4, inclusive o token ausente da saída do processo),
unitários de token, membership e lookup, plano do lookup (1 linha pelo índice único) e o
laboratório `scripts/invitation-demo.sh` contra o Keycloak real. **Mutações:** 10 injetadas, 9
reprovadas; a sobrevivente, o convite lido sem `FOR UPDATE`, é equivalente hoje porque as três
operações sobre convites já se serializam pelas linhas de OWNER (ADR-017, consequências).

## 12. Revogação por perda de autoridade (`GOV-33`, 2026-12-23)

Quando quem emitiu um convite perde a autoridade de conceder aquele papel, o convite pendente é
revogado na mesma transação que tirou a autoridade. Recuperar o papel ou a membership depois não o
reativa: `REVOKED` é terminal (trigger `invitations_guard_transition`).

| Mudança em quem convidou | Convites pendentes dele | Por quê |
|---|---|---|
| Removido da organização | Todos revogados | Membership revogada não concede nada |
| ADMIN rebaixado a MANAGER, MEMBER ou VIEWER | Todos revogados | Esses papéis não convidam |
| OWNER rebaixado a ADMIN | Só os de OWNER são revogados | A matriz deixa o ADMIN conceder os demais |
| ADMIN promovido a OWNER | Nenhum muda | O OWNER concede todos; nada é lido |
| Troca entre papéis que não convidam | Nenhum muda | Nada podia deixar de ser concedível; nada é lido |
| Recupera o papel depois | Os revogados continuam revogados | É preciso um convite novo |

Nunca mudam: convites aceitos (histórico), já revogados (sem segundo evento), vencidos (mantêm o
significado de `EXPIRED`, derivado do tempo, e seguem inúteis para o aceite), convites de outros
emissores e de outras organizações.

**Auditoria.** Um evento `invitation.revoked_on_authority_loss` por convite efetivamente revogado,
atribuído a quem fez a mudança de membership e com o mesmo `correlation_id` do evento de membership.
Nenhum token, hash ou endereço.

**Desempenho.** `EXPLAIN ANALYZE` como `nexus_app`, com dados sintéticos commitados, medição dentro
de uma transação desfeita e limpeza no fim, no banco descartável do laboratório. São números de
laboratório, não SLA de produção:

| Convites pendentes do emissor (mais o mesmo número de outro emissor) | Rebaixamento OWNER → ADMIN | Remoção |
|---|---|---|
| 10 | 1 revogado, 0,65 ms | 9 revogados, 0,49 ms |
| 1.000 | 100 revogados, 4,8 ms | 900 revogados, 27 ms |
| 10.000 | 1.000 revogados, 41 ms | 9.000 revogados, 281 ms |

Localizar as linhas custa cerca de 4 ms mesmo com 20 mil convites na organização; o resto é a escrita
de cada linha e de seus índices. Por isso não foi criado índice. Numa primeira medição, as linhas
inseridas na mesma transação faziam o PostgreSQL reconferir as chaves estrangeiras em cada
`UPDATE`, o que dobrava o tempo. Esse efeito não existe em produção, e a medição foi refeita.

**Provas.**

- `IssuedInvitationRevocationIntegrationTest` (11): pool de uma conexão para alternar entre
  organizações na mesma conexão física.
- `IssuedInvitationRevocationConcurrencyIntegrationTest` (4).
- `IssuedInvitationRevocationTest` (8, unitário, matriz real).
- Revogação por HTTP com correlação em `MemberHttpIntegrationTest`; corridas do aceite em
  `InvitationAcceptanceConcurrencyIntegrationTest`.
- **Mutações:** 9 de 9 reprovadas.
- **Laboratório com Keycloak real** (`scripts/invitation-demo.sh`, parte 3).

## 13. Página de aceite (`WEB-04`, 2026-12-27)

O convite chega à pessoa convidada como um link para a interface:

```
<origem da aplicação>/invitation#token=<token>
```

O token fica no **fragmento**, a parte do endereço que o navegador não envia a servidor nenhum.
Num caminho ou numa query string ele seria gravado em log de acesso, proxy, trace e `Referer` no
instante em que o link fosse aberto; no fragmento, só é transmitido uma vez, no corpo de
`POST /app/api/v1/invitations/accept`. A página não o grava em web storage nem em cookie
([interface web](WEB_FRONTEND.md), seção 3.2).

| Situação | O que a página faz |
|---|---|
| Link sem token, com mais de um, ou com um valor que não tem a forma de token (43 caracteres URL-safe) | Diz que o link está incompleto. Nenhuma requisição de aceite sai |
| Pessoa sem sessão | Explica o convite e oferece a entrada em outra aba; quando a sessão aparece, segue sozinha. O login não leva o token: o destino depois do login é fixo |
| Pessoa com sessão | Diz com que conta ela entrou e o que aceitar significa. O aceite sai de um botão, uma vez; abrir o link não aceita nada |
| O fragmento muda com a página aberta (outro link de convite colado na mesma aba, ou o histórico) | A página se recarrega e lê o que o endereço diz agora: nunca mostra um endereço e aceita o convite de outro |
| Aceito | Vai para a página da organização, substituindo no histórico o endereço que guardava o token. O botão continua ocupado até o navegador sair, para que o token já usado não seja enviado de novo |
| Recusado | Explica pelo código da recusa (tabela da seção 11), sem repetir texto do servidor |

O fragmento é reservado ao token: o link "Ir para o conteúdo" da página, que nas outras é uma
âncora comum, aqui só move o foco, porque segui-lo trocaria o token por `#main` e uma recarga não
encontraria convite algum.

Duas observações sobre as recusas, do ponto de vista de quem aceita:

- `404 invitation.not_found` cobre o token desconhecido e o convite emitido para outro e-mail. O
  backend não distingue os dois, e a página também não: ela sugere conferir a conta.
- `409 organization.membership_already_exists` só é alcançado quando outro pedido grava a
  membership da mesma pessoa no mesmo instante (a chave primária decide o vencedor). Não é o caso
  da membership revogada, que o aceite reativa (seção 11.1). A página diz que a participação foi
  registrada pelo outro pedido e aponta a lista de organizações.

A emissão pela interface chegou com `WEB-06` (seção 14). **Provas da página:** `invitation.spec.js` (backend simulado: cada estado e
cada recusa, um aceite por mais que o botão seja acionado, o token só no corpo do aceite, em nenhum
endereço pedido pela página nem no `Referer`, o convite do endereço atual quando outro link é
colado na aba), `keyboard.spec.js` (o link de pular para o conteúdo não altera o endereço do
convite) e `onboarding.spec.js` (aplicação e Keycloak reais: o convite recusado para a conta errada
continua válido, e a pessoa convidada entra pela outra aba, aceita e passa a ver a organização).

## 14. Emissão, lista e revogação pela interface (`WEB-06`, 2026-12-28)

A página de membros (`/members?organization=<id>`) passou a emitir, listar e revogar convites
([interface web](WEB_FRONTEND.md), seção 3.3). Nada mudou neste backend: a tela usa as três rotas
da seção 6, implementadas na seção 10, como elas são.

| Regra deste documento | Como a tela a respeita |
|---|---|
| O token é devolvido uma única vez, e só o hash é guardado (seção 3) | O link `/invitation#token=<token>` é montado no navegador e mostrado uma vez, no mesmo diálogo que criou o convite. Desde o envio da criação o diálogo não fecha por Escape, por clique fora, por botão de fechar nem por "Cancelar" (fechado durante o pedido, existiria um convite cujo link ninguém viu); com o link na tela, só "Já copiei o link" o fecha. O link não vai para web storage, cookie, endereço, aviso nem console. A resposta sem um token na forma esperada é tratada como alteração sem confirmação |
| Nenhum e-mail é enviado: a entrega do P0 é o token mostrado uma vez a quem convida (seção 3, premissa A8) | O formulário diz isso antes do envio, e o diálogo do link diz que a entrega é de quem convidou |
| Um link perdido não é recuperável (seção 3) | A tela orienta a revogar o convite e criar outro |
| Um convite pendente por endereço (seção 5) | `409 invitation.already_pending` aparece no campo do e-mail, com a orientação de revogar o pendente na lista |
| OWNER convida qualquer papel; ADMIN, qualquer um menos OWNER; os demais não convidam (matriz, N1) | O formulário só oferece os papéis que a pessoa pode conceder; gestor não vê a lista de convites, e membro e leitor não leem a página. Isso é cortesia: quem decide é a API, e a recusa é explicada |
| O convite vale 7 dias, até um instante (seção 5, `GOV-28`) | O diálogo do link e a entrada do convite pendente mostram o dia **e a hora** do vencimento, no fuso do navegador: dito só como dia, a tela prometeria horas que o backend não dá |
| O e-mail convidado é guardado normalizado, sem espaços em volta e em caixa baixa (seções 4 e 8) | A lista mostra o endereço como o backend o guardou, e não como foi digitado |
| Só o aceite cria a participação (seção 11) | A lista mostra o convite como "Pendente", com o vencimento, até a pessoa aceitar |
| No aceite, a conferência do destinatário vem antes da do estado (seção 11): link aberto por outra conta responde `404 invitation.not_found`, revogado ou não | O cenário contra a aplicação real que prova a revogação usa a conta para a qual o convite foi emitido, e confere `409 invitation.not_pending` e o texto "Este convite não está mais disponível" |
| Perda de autoridade revoga os convites emitidos (`GOV-33`, seção 12) | A confirmação de remover alguém e o diálogo de alterar papel avisam antes, e as duas listas são lidas de novo depois da alteração (quando o diálogo fecha), de modo que os convites revogados aparecem como "Revogado" |

**Provas da tela:** `members.spec.js` das páginas (backend simulado: cada papel, cada recusa, o
link mostrado uma vez e ausente de web storage, cookie, endereço e avisos, e do documento depois que
o diálogo fecha; um pedido por mais que o botão seja acionado), a regra de lint que proíbe escrever
no console e `members.spec.js` contra a aplicação e o Keycloak reais (a proprietária
convida, recebe o link uma vez, a pessoa convidada aceita com a conta dela, e um convite revogado
na tela é recusado à própria pessoa convidada com `409 invitation.not_pending`). O convite vencido só é exercitado com resposta simulada e nos testes
deste backend: reproduzi-lo no ambiente real exigiria esperar os 7 dias.
