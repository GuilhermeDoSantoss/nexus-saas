# ADR-015 — Escrita restrita do nome de exibição (`GOV-27`)

- **Status:** **Aceito** pelo responsável pelo projeto em 2026-12-23 (`GOV-27`, alternativa W1),
  condicionado a este ADR e à demonstração dos controles, feita no PR que o implementa.
- **Data:** 2026-12-23
- **Capacidades afetadas:** Identity and Access Management; Organizations; Tenant Isolation
- **Prioridade:** P0

> **English summary.** Colleagues must see names, not identifiers. The name comes from the identity
> provider at sign-in, but the runtime role can only insert identities and cannot read them, so it
> cannot update one. Decision: a single `SECURITY DEFINER` function,
> `identity_profile.record_display_name(issuer, subject, name)`, owned by a dedicated `NOLOGIN` role
> whose only privileges are reading issuer, subject and display name of identities and updating the
> display name; executable by the runtime role only; it returns nothing. Names are read through a
> restricted lookup that answers only for active members of the transaction's organization. The
> realm gets a dedicated scope that emits only the `name` claim. The database guarantees the
> function can change nothing but the display name; that the issuer and subject are the signed-in
> person's is the application's guarantee.

## Contexto

A colaboração (`ACC-02`, `GOV-25` A) e a futura atribuição de tarefas mostram pessoas por
identificador. O responsável aprovou o objetivo: nome de exibição vindo do provedor OIDC,
persistência mínima, atualização no login, sem consulta ao provedor por colaborador listado e sem
API administrativa do Keycloak.

Restrição do `IAM-04`: a runtime (`nexus_app`) só **insere** em `identities` e não lê a tabela, para
não poder enumerar as pessoas de todos os clientes. Atualizar uma linha por emissor e sujeito exige
ler essas colunas; `INSERT ... ON CONFLICT DO UPDATE` também. Provado num PostgreSQL 17 descartável:
sem `SELECT`, os dois recebem `permission denied`.

## Decisão

1. **Claim mínima.** Escopo dedicado `nexus-display-name` no realm, com um único mapper de nome
   completo, só no ID token (nem access token, nem user-info). O BFF pede `openid` e esse escopo. O
   escopo padrão `profile` não é usado: traria nome de usuário, nomes separados, foto, data de
   nascimento e outros.
2. **Coluna** `identities.display_name`, opcional, com `CHECK` que espelha as regras de limpeza do
   valor de domínio `DisplayName` (NFC, 1 a 150 code points, sem caracteres de controle ou de
   direção de texto, espaços simples, sem espaço nas pontas). Não é chave nem única.
3. **Escrita** por `identity_profile.record_display_name(p_issuer, p_subject, p_display_name)`:
   `LANGUAGE sql`, `VOLATILE`, `SECURITY DEFINER`, `search_path = pg_catalog, pg_temp`, retorno
   `void`; um único `UPDATE ... SET display_name ... WHERE issuer = ... AND subject = ... AND
   display_name IS DISTINCT FROM ...`. Dona: `nexus_profile_writer` (`NOLOGIN`, sem `SUPERUSER`,
   `BYPASSRLS`, `CREATEROLE` ou `CREATEDB`), com `SELECT (issuer, subject, display_name)`, `UPDATE
   (display_name)`, `USAGE` em `public` e uma policy por comando. `EXECUTE` só para `nexus_app`.
   Schema próprio `identity_profile`, de `nexus_migrator`, criado pela infraestrutura (o schema
   `lookup` aceita só funções de leitura).
4. **Leitura** por `lookup.display_names(uuid[])` (receita do ADR-013): devolve nome só das
   identidades pedidas que têm membership **ativa** na organização da transação (`app.tenant_id`);
   sem contexto, nada. Uma chamada por página.
5. **Valor.** Nome ausente, vazio ou inválido limpa o nome guardado: o último login é a fonte. Não
   há histórico de nomes.

## Fronteira de confiança

| Garantia | Quem garante |
|---|---|
| A função só altera `display_name`; nunca `id`, `issuer`, `subject` ou `created_at` | PostgreSQL (privilégios por coluna da dona) |
| O valor obedece às regras de limpeza | PostgreSQL (`CHECK`) e o domínio |
| A função não diz se um emissor e sujeito existem | PostgreSQL (retorno `void`) |
| A role de escrita não alcança outra tabela nem outra coluna | PostgreSQL (grants e policies exatos, verificados no build) |
| O emissor e o sujeito são os da pessoa que acabou de entrar | **Aplicação**: o login do BFF passa os valores do ID token validado (assinatura, emissor, audiência, expiração, nonce) e nenhum outro código chama a função |
| Nome lido só por colegas ativos da organização | PostgreSQL (função de leitura filtra pela organização da transação) e o resolvedor de tenant |

`SECURITY DEFINER`, sozinho, não prova de quem é a linha alterada. Impacto de uma chamada indevida
pela runtime (por exemplo, uma injeção de SQL): sobrescrever o nome de exibição de alguém cujo
emissor e sujeito o atacante já conheça. O nome não decide nada (autorização, identidade,
auditoria); o dano é de exibição, desfeito no próximo login da pessoa.

## Alternativas

| Alternativa | Por que não |
|---|---|
| W2 — contexto de identidade na transação (`app.identity_id`) com policies por identidade | Segundo mecanismo de contexto paralelo ao de tenant; muda o executor de transações e as regras de arquitetura |
| W3 — tabela só de inserção com o histórico de nomes | Guarda nomes antigos sem finalidade |
| W4 — nome só no primeiro registro | Identidades antigas sem nome; troca de nome nunca aparece |
| Dar `SELECT (issuer, subject)` e `UPDATE (display_name)` à runtime | Volta a permitir enumerar todas as identidades de todos os clientes |
| Dar a escrita à role de lookup | Mistura leitura e escrita numa role que o ADR-013 define como só de leitura |
| Consultar o Keycloak na listagem | Credencial administrativa na aplicação e uma chamada externa por página |

## Consequências

- **Operação:** a role e o schema novos são criados pelo script de provisionamento
  (`infra/postgres/init/10-provision-roles.sh`). Um banco já existente precisa do passo do runbook
  de falha de migration antes de atualizar; sem ele, a precondição do changeset interrompe a
  migração com mensagem explícita, sem aplicar nada.
- **Catálogo:** a declaração de `identities` passou a listar os grants e as policies exatos da role
  de escrita; o verificador de tabelas globais reprova qualquer diferença nos dois sentidos. A
  função, o schema e a role têm prova própria (`DisplayNameStoreIntegrationTest`).
- **Dados pessoais:** um dado novo, o nome que a pessoa cadastrou no provedor; exibido só a colegas
  ativos da mesma organização; fora de auditoria e logs; entra no backup como qualquer coluna.
- **Revisão:** qualquer outra função de escrita em `identities`, ou qualquer privilégio a mais da
  role de escrita, exige novo ADR.
