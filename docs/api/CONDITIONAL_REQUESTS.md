# Precondições HTTP e concorrência otimista (`API-04`)

> **English summary.** Resources that can be changed by several people carry a version. Reads
> answer with a strong `ETag` naming it; a change must send it back in `If-Match`. The update
> statement compares the version and writes in one step, so of two changes made from the same
> version exactly one is confirmed and the other is told its copy is stale (`412`), with nothing
> written and nothing audited. A missing `If-Match`, or `*`, is `428`; a value that is not exactly
> one entity tag is `400`. The shared support only translates headers; authorization, the version
> comparison and the audit stay with each resource.

**Estado:** implementado em 2026-12-24 e usado pela configuração da organização (`ORG-03`).
Projetos e tarefas usarão o mesmo suporte (`PRJ-03`, `TSK-03`).

## 1. Contrato

| `If-Match` enviado | Resposta | Por quê |
|---|---|---|
| A tag forte da versão atual, como veio no `ETag` (`"3"`) | `200` com o novo `ETag` | Precondição satisfeita |
| Ausente | `428 request.precondition_required` | A alteração exige dizer de qual versão partiu (RFC 6585) |
| `*` | `428 request.precondition_required` | Pela RFC 9110, `*` vale para qualquer versão existente: não protege contra sobrescrita |
| Fora da sintaxe (`3`, `"3`, vazio, espaço dentro das aspas) | `400 request.invalid_precondition` | Não é uma tag de entidade |
| Lista (`"3", "4"`), inclusive duas linhas de `If-Match` | `400 request.invalid_precondition` | Cada alteração nomeia uma única versão |
| Tag fraca (`W/"3"`) | `412` do recurso | `If-Match` usa comparação forte, em que tag fraca nunca corresponde |
| Tag forte que não é versão (`"-1"`, `"abc"`, mais de 18 dígitos) | `412` do recurso | Sintaxe válida que não pode corresponder |
| Tag forte de versão antiga | `412` do recurso | Outra alteração foi confirmada antes |

O `412` usa o código do recurso (`organization.version_mismatch` na organização). Todas as respostas
de erro são Problem Details com `code` e `correlationId`, e nenhuma ecoa o valor enviado.

**Ordem das verificações.** Sessão, CSRF e organização da rota vêm antes; o `If-Match` é lido antes
da matriz de permissões. Por isso um membro sem permissão que também omite o cabeçalho recebe
`428`, e não `403`. Isso não revela nada: ele já é membro e lê a organização. Quem não é membro
recebe `404` antes de qualquer precondição.

## 2. Exemplos

```http
GET /app/api/v1/organizations/{tenantId}
→ 200  ETag: "3"
```

```http
PATCH /app/api/v1/organizations/{tenantId}
If-Match: "3"
X-XSRF-TOKEN: …
{"name": "Empresa A"}
→ 200  ETag: "4"
```

```http
PATCH … If-Match: "3"     (outra pessoa já confirmou a versão 4)
→ 412 {"type": "/problems/precondition-failed", "code": "organization.version_mismatch", …}
```

```http
PATCH … (sem If-Match)
→ 428 {"type": "/problems/precondition-required", "title": "Precondition required",
       "status": 428, "code": "request.precondition_required",
       "detail": "Send If-Match with the ETag of the version you read.", "correlationId": "…"}
```

## 3. Garantia de concorrência

A comparação está na própria instrução de escrita:

```sql
update public.tenants set name = :name, version = version + 1
 where id = :id and version = :expectedVersion and status = 'ACTIVE'
returning version
```

Zero linhas significa que a versão mudou ou que a organização não está ativa. Não há "ler, comparar
em Java e escrever". No `ORG-03` existe ainda uma camada anterior: o caso de uso trava as linhas dos
OWNERs e compara a versão sob esse lock. As duas camadas têm teste próprio.

Provas, contra PostgreSQL real:

- **Dez alterações a partir da mesma versão**, cada uma em sua transação e conexão, partindo juntas
  de uma barreira: uma confirmada, nove `412`, versão 1, um único evento de auditoria. Em seguida,
  quem lê a versão nova altera normalmente.
- **Duas alterações no nível do repositório:** só uma grava.
- **Falha de auditoria:** desfaz o nome e a versão.

## 4. Implementação

| Componente | Responsabilidade |
|---|---|
| `shared.adapter.inbound.web.VersionPrecondition` | `entityTag(version)` e `expectedVersion(ifMatch, stale)`: as respostas `428` e `400` e a decisão de que uma tag válida não corresponde |
| `PreconditionRequiredException`, `InvalidPreconditionException` | Os dois erros de plataforma, categorias `PRECONDITION_REQUIRED` (nova, `428`) e `INVALID_INPUT` |
| Recurso (por exemplo, `StaleOrganizationVersionException`) | O próprio `412` e a comparação na escrita |

O domínio e a aplicação recebem só a versão numérica; nenhum tipo HTTP entra nessas camadas. O
`ETag` descreve uma representação igual para todos que podem lê-la: uma versão por recurso é um
validador correto. Um recurso cuja representação variasse por pessoa exigiria outro esquema.

## 5. Como o frontend reage

| Resposta | Comportamento esperado |
|---|---|
| `412` | Recarregar o recurso, mostrar o valor atual e deixar a pessoa decidir se reaplica a mudança |
| `428` ou `400` | Defeito do cliente: a tela sempre envia o `ETag` lido |
| `200` | Guardar o novo `ETag` para a próxima alteração |
