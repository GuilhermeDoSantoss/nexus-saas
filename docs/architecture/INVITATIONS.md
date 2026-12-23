# Convites de colaboradores (`ACC-03`): desenho proposto

> **English summary.** Proposed design for organization invitations, written before any code
> because three product decisions are still open: the validity period (`GOV-28`), who may list
> invitations (`GOV-29`) and how acceptance will prove that the signed-in person is the intended
> recipient (`GOV-30`, needed by `ACC-04`, not by this one). An OWNER or ADMIN invites an e-mail
> address with a role; the server generates a 256-bit token, stores only its SHA-256 hash, and
> returns the token once in the creation response (the P0 delivery is "shown once to the inviter",
> no e-mail is sent). An invitation never grants access: only a future acceptance (`ACC-04`) creates
> a membership. The table is tenant-scoped under forced Row-Level Security; the runtime role cannot
> even read the hash. Expiry is derived from `expires_at` against an injected clock, without jobs;
> one pending invitation per address is enforced by a partial unique index; revocation and the
> lazy expiry are single guarded `UPDATE`s; the inviter is re-validated under the member
> administration lock. Creation and revocation are audited in the same transaction, never with
> the token, the hash or the address.

**Estado:** proposta, **sem código**. Depende das decisões `GOV-28` e `GOV-29`. A `GOV-30` só
bloqueia o `ACC-04`.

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
| `GET /app/api/v1/organizations/{tenantId}/invitations` | Depende do `GOV-29` | `200`, sem token nem hash, estado efetivo |
| `DELETE /app/api/v1/organizations/{tenantId}/invitations/{invitationId}` | `INVITATION_REVOKE` (OWNER; ADMIN exceto convite de OWNER) | `204` |

Sem consulta individual, reenvio ou edição: não há requisito que os peça.

| Erro | Quando | `code` |
|---|---|---|
| `400` | Endereço ou papel inválido | `invitation.invalid_email`, `request.validation_failed` |
| `403` | Papel sem a ação; ADMIN com papel OWNER; organização suspensa; sem CSRF | `authorization.permission_denied`, `tenant.suspended`, `auth.csrf_rejected` |
| `404` | Organização sem membership ativa; convite inexistente ou de outra organização | `tenant.not_found`, `invitation.not_found` |
| `409` | Já existe convite pendente para o endereço; revogar convite vencido ou terminal; papel do ator mudou durante a requisição | `invitation.already_pending`, `invitation.not_pending`, `organization.membership_changed_concurrently` |
| `503` | Banco indisponível ou espera de lock estourada | `platform.dependency_unavailable` |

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
  auditoria. Listagem: pelo índice `(tenant_id, status, created_at, id)`; paginação por cursor se a
  `GOV-29` aprovar a listagem (`API-02` ainda não existe; o `ACC-02` tem cursor próprio).
- Logs estruturados sem endereço nem token. Métricas futuras (`OBS`) por resultado
  (`created`, `revoked`, `already_pending`, `denied`), nunca por identificador, endereço ou token.
  Indicadores de produto (criados, aceitos, taxa e tempo até o aceite, vencidos, revogados, tempo
  até o primeiro colaborador ativo) dependem do `ACC-04` e não têm valor medido.
