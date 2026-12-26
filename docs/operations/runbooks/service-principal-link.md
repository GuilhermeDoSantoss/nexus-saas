# Runbook: vincular um service principal a uma organização

> **Summary (EN):** An integration client (Client Credentials) acts for exactly one organization,
> through a link the operator records in `service_principal_links` (`IAM-05`,
> [ADR-016](../../adr/ADR-016-service-principal-links.md)). The application has no privilege on
> that table and no route that writes it: linking, revoking and relinking are done here, as the
> database administrator. The SQL blocks below are executed verbatim by
> `ServicePrincipalLinkIntegrationTest`, so a change to them is tested.

Relacionados: [diagnóstico de autenticação](authentication-diagnosis.md),
[sequência M2M](../../architecture/sequence/m2m-authentication.md).

## Quando usar

- Um cliente vai integrar um sistema próprio e recebeu, no Keycloak, um client com Client
  Credentials e os scopes de que precisa (`IAM-01`).
- O vínculo de um integrador precisa ser encerrado (contrato terminado, segredo vazado, troca de
  organização).

Um service principal tem **no máximo um** vínculo ativo. Um integrador que atende duas
organizações recebe dois clients, um por organização.

## Pré-requisitos

- Acesso de administrador ao PostgreSQL (`psql` como `postgres`). A role da aplicação não escreve
  nesta tabela, por desenho.
- O identificador da organização (`tenant_id`), confirmado com o OWNER que pediu a integração.
- O emissor e o sujeito do client:
  - **Emissor:** o `iss` dos tokens do realm, por exemplo `http://localhost:8180/realms/nexus` no
    ambiente local. Precisa ser exatamente o configurado na aplicação.
  - **Sujeito:** o `sub` de um token emitido para o client. No Keycloak é o identificador do
    *service account* do client (em *Clients* → o client → *Service account roles* → o link do
    usuário de serviço), não o `client_id`.

Nenhum segredo entra no banco: o segredo do client fica só no Keycloak.

## Vincular

Variáveis do `psql`: `tenant_id`, `issuer` e `subject`.

```bash
docker compose exec -T postgres psql -U postgres -d nexus \
  -v tenant_id=<organização> -v issuer=<iss> -v subject=<sub>
```

<!-- runbook:link -->
```sql
insert into public.service_principal_links (tenant_id, issuer, subject)
values (:'tenant_id', :'issuer', :'subject');
```

Se o principal já tem vínculo ativo com outra organização, o `insert` falha com
`duplicate key value violates unique constraint "service_principal_links_one_active"`: revogue o
vínculo antigo antes. Se o par já existiu nesta organização e foi revogado, o `insert` falha pela
chave primária: use **Revincular**.

## Revogar

<!-- runbook:revoke -->
```sql
update public.service_principal_links
   set status = 'REVOKED', revoked_at = now()
 where tenant_id = :'tenant_id' and issuer = :'issuer' and subject = :'subject'
   and status = 'ACTIVE';
```

Vale na próxima requisição: cada requisição consulta o vínculo de novo; nada fica em cache. Um
token já emitido continua válido no Keycloak até expirar, mas deixa de alcançar a organização.
Para encerrar também o acesso ao Keycloak, desative o client ou troque o segredo lá.

## Revincular

<!-- runbook:relink -->
```sql
update public.service_principal_links
   set status = 'ACTIVE', revoked_at = null
 where tenant_id = :'tenant_id' and issuer = :'issuer' and subject = :'subject'
   and status = 'REVOKED';
```

## Consultar

<!-- runbook:list -->
```sql
select tenant_id, issuer, subject, status, created_at, revoked_at
  from public.service_principal_links
 where issuer = :'issuer' and subject = :'subject'
 order by created_at;
```

## Verificação

- `UPDATE 1` na revogação e na revinculação; `UPDATE 0` significa que o estado não era o esperado.
- A consulta mostra no máximo uma linha `ACTIVE` para o principal.
- A função usada pela aplicação responde só pela organização perguntada:
  `select * from lookup.service_principal_link(:'issuer', :'subject', :'tenant_id');` devolve o
  status da organização com o vínculo ativo e nenhuma linha sem ele.

## Validação em runtime

Executado em 2026-12-23 no ambiente do Compose, com `scripts/service-principal-link-demo.sh`, que
extrai os blocos SQL deste arquivo e os executa como administrador: token real de Client Credentials
do client `nexus-integration-sample` (emissor e sujeito lidos do token, sem claim de tenant);
`link` para a organização A; a função, chamada pela role da aplicação, respondeu `ACTIVE` para A e
nada para B; um segundo vínculo ativo foi recusado por `service_principal_links_one_active`; a role
da aplicação recebeu `permission denied for table service_principal_links`; `/api/v1` respondeu
`403` ao token vinculado, porque nenhuma operação de integração existe; `revoke`, `relink` e `list`
se comportaram como descrito. 13 de 13 verificações, também na segunda execução seguida.

## Não validado em runtime

- Com o vínculo ativo, o client lê projetos e tarefas da organização vinculada pela API de
  integração (`API-07`, [API de integração](../../architecture/INTEGRATION_API.md)); revogar
  interrompe a leitura na requisição seguinte, provado por `scripts/integration-api-demo.sh`.
- Rotação de segredo e desativação do client no Keycloak não fazem parte deste runbook.
