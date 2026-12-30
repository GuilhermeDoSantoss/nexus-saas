# Precondições HTTP e concorrência otimista (`API-04`)

> **English summary.** A resource that several people can change carries a version. A read answers
> with a strong `ETag` naming the version and, when the body differs by caller, that difference
> (`"3.owner"`). A change must send `If-Match`, evaluated as RFC 9110 defines it: a list is true when
> any listed tag matches under strong comparison. The use case evaluates it after its normal checks
> (permission, membership), so those refusals win, and the update compares the version and writes
> in one statement: of two changes made from the same version exactly one is confirmed, the other
> gets `412`, with nothing written and nothing audited. A missing `If-Match`, or `*`, is `428` by
> a Nexus rule; invalid syntax is `400`.

**Estado:** implementado em 2026-12-24 e usado pela configuração da organização (`ORG-03`).
Projetos e tarefas usam o mesmo suporte (`PRJ-03`, `TSK-03`). Revisado no mesmo dia contra o texto
das RFCs; a seção 7 registra o que mudou e por quê.

## 1. Contrato

| `If-Match` enviado | Natureza pela HTTP | Resposta |
|---|---|---|
| A tag atual, como veio no `ETag` (`"3.owner"`) | Condição verdadeira | `200` com o novo `ETag` |
| Lista com a tag atual entre outras (`"2.owner", "3.owner"`) | Condição verdadeira: basta uma corresponder | `200` |
| Duas linhas de `If-Match` | É a mesma lista (RFC 9110, seção 5.3) | Igual à lista |
| Ausente | Precondição ausente | `428 request.precondition_required` |
| `*` | Sintaxe válida, verdadeira para qualquer recurso existente | `428 request.precondition_required`, por regra do Nexus (seção 3) |
| Tag fraca (`W/"3.owner"`) | Válida; nunca corresponde na comparação forte | `412` do recurso |
| Tag de outro papel (`"3.admin"`) ou sem papel (`"3"`) | Válida; descreve outra representação | `412` do recurso |
| Tag que não é versão (`"-1.owner"`, `"abc.owner"`, mais de 18 dígitos) | Válida; não pode corresponder | `412` do recurso |
| Tag de versão antiga, ou lista em que nenhuma corresponde | Condição falsa | `412` do recurso |
| Valor vazio, ou só vírgulas | Lista vazia, válida (seção 5.6.1.2); condição falsa | `412` do recurso |
| Fora da sintaxe (`3`, `"3`, `W/3`, espaço dentro das aspas, tags sem vírgula entre elas) | Sintaxe inválida | `400 request.invalid_precondition` |
| `*` dentro de uma lista | Inválido pela seção 13.1.1 | `400 request.invalid_precondition` |
| Mais de 16 elementos | Limite do Nexus ("número razoável", seção 5.6.1.2) | `400 request.invalid_precondition` |
| Cabeçalhos acima de 8 KB no total | Recusado pelo Tomcat antes da aplicação | `400 request.rejected`, no formato de erro da API (seção 6) |

O `412` usa o código do recurso (`organization.version_mismatch` na organização). As respostas da
aplicação são Problem Details com `code` e `correlationId`, e nenhuma ecoa o valor enviado.

**Ordem das verificações (RFC 9110, seção 13.2.1).** Recusas que não dependem do `If-Match` vêm
antes e o ignoram: sessão e CSRF, organização da rota (`404`), matriz de permissões (`403`), nome
inválido (`400`) e mudança de papel ou de associação durante a requisição (`409`, `404`). Só depois
o caso de uso avalia a precondição. Um ADMIN que tenta renomear recebe `403`, com qualquer
`If-Match` ou sem nenhum.

## 2. O `ETag` e o que ele representa

A RFC 9110 (seção 8.8.1) exige que um validador forte mude sempre que mudar algo observável no corpo
de um `200` a `GET`. O corpo de uma organização traz o papel de quem lê. Por isso a tag nomeia a
versão e esse papel:

- `"3.owner"` para um OWNER e `"3.admin"` para um ADMIN, na mesma versão;
- quando o papel de alguém muda, a tag dessa pessoa muda, sem mudança de versão;
- a tag que ela guardava deixa de corresponder (`412`), e a pessoa relê.

As outras partes do corpo (nome, slug e status) só mudam junto com a versão ou não mudam:

- o nome muda pelo `UPDATE` que incrementa a versão;
- o slug é imutável;
- o status só muda pela suspensão e pela reativação (`ORG-04`), que incrementam a versão
  (`OrganizationSuspensionIntegrationTest`).

**Projetos (`PRJ-01` a `PRJ-03`): a versão sozinha.** O corpo de um projeto é igual para todo membro
que pode lê-lo: nenhum papel, permissão ou atribuição de quem lê aparece nele. A tag é só a versão
(`"0"`, `"1"`), emitida por `VersionPrecondition.entityTag(long)` e lida por
`VersionPrecondition.condition(String)`, sem variante; uma tag com variante (`"1.owner"`) nunca
corresponde a um projeto. Toda alteração de projeto passa pelo trigger `projects_stamp_revision`,
que grava a versão anterior mais um e o instante da alteração: a aplicação não tem permissão de
escrever a versão, então nenhuma alteração pode manter a tag com um corpo diferente
([consulta e alteração de projetos](../architecture/PROJECT_ACCESS.md)).

## 3. A política para `*`

Pela RFC 9110, `If-Match: *` é verdadeiro sempre que o recurso existe, então não diz de qual versão
o cliente partiu. A RFC 6585 justifica exigir requisições condicionais "para que o servidor possa
garantir que os clientes trabalham com as cópias corretas", e o `*` não dá essa garantia. Aceitá-lo
permitiria sobrescrever sem ler.

| Resposta considerada | Por que não, ou por que sim |
|---|---|
| `200` (seguir a RFC à letra) | Reabre a atualização perdida que o produto proíbe |
| `400` | Seria chamar de inválida uma sintaxe válida |
| `412` | A condição é verdadeira, não falsa |
| **`428`, com orientação própria** | A precondição exigida, uma versão específica, não veio. É a escolha |

O código é o mesmo da ausência (`request.precondition_required`), e o `detail` diz que `*` não
nomeia versão e pede o `ETag` lido.

## 4. Exemplos

```http
GET /app/api/v1/organizations/{tenantId}
→ 200  ETag: "3.owner"
       Cache-Control: no-cache, no-store, max-age=0, must-revalidate
```

```http
PATCH /app/api/v1/organizations/{tenantId}
If-Match: "3.owner"
X-XSRF-TOKEN: …
{"name": "Empresa A"}
→ 200  ETag: "4.owner"
```

```http
PATCH … If-Match: "3.owner"     (outra pessoa já confirmou a versão 4)
→ 412 {"type": "/problems/precondition-failed", "code": "organization.version_mismatch", …}
```

```http
PATCH … (sem If-Match)
→ 428 {"type": "/problems/precondition-required", "title": "Precondition required",
       "status": 428, "code": "request.precondition_required",
       "detail": "Send If-Match with the ETag of the version you read.", "correlationId": "…"}
```

```http
PATCH … If-Match: *
→ 428 {… "code": "request.precondition_required",
       "detail": "If-Match: * names no version and is not accepted here. Send If-Match with the
                  ETag of the version you read.", …}
```

**Cache.** A RFC 6585 proíbe guardar um `428` em cache. O Spring Security escreve `Cache-Control:
no-cache, no-store, max-age=0, must-revalidate` em todas as respostas da API, e um teste HTTP confere
isso no `428`.

**Mensagens.** O `code` é estável e é a chave para traduzir a mensagem no frontend. O `detail` é um
texto fixo em inglês que orienta o reenvio e nunca contém o valor enviado.

## 5. Garantia de concorrência

A comparação está na própria instrução de escrita, com a versão que o caso de uso acabou de ler e
que o `If-Match` aceita:

```sql
update public.tenants set name = :name, version = version + 1
 where id = :id and version = :expectedVersion and status = 'ACTIVE'
returning version
```

Zero linhas significa que a versão mudou entre a leitura e a escrita, ou que a organização não está
ativa: `412`, nada gravado. Uma lista no `If-Match` não afrouxa nada. Ela só decide se a versão lida é
aceitável, e a escrita continua presa a essa versão.

**Provas contra PostgreSQL real:**

- Dez alterações a partir da mesma versão, cada uma em sua transação e conexão, partindo juntas de
  uma barreira: uma confirmada, nove `412`, versão 1, um único evento de auditoria. Em seguida, quem
  lê a versão nova altera normalmente.
- Duas alterações no nível do repositório: só uma grava.
- Falha de auditoria: desfaz o nome e a versão.
- No laboratório, com o Keycloak real e a rota HTTP: oito `PATCH` simultâneos com a mesma tag
  resultam em um `200` e sete `412`. O PostgreSQL mostra a versão avançando uma vez e só as
  alterações confirmadas na auditoria.

## 6. Implementação e limites

| Componente | Camada | Responsabilidade |
|---|---|---|
| `VersionPrecondition` | `shared.adapter.inbound.web` | Emite a tag (`entityTag`) e converte o cabeçalho em `VersionCondition`, sem recusar nada |
| `VersionCondition` | `shared.application.usecase` | O `If-Match` já interpretado, sem tipo HTTP: ausente, `*`, inválido ou um conjunto de versões aceitas; `requireMatch` decide `428`, `400` ou o `412` do recurso |
| `PreconditionRequiredException`, `InvalidPreconditionException` | `shared.application.usecase` | Os erros `428` e `400`, lançados quando o caso de uso avalia |
| Recurso (por exemplo, `StaleOrganizationVersionException`) | Módulo | O próprio `412` e a escrita presa à versão |

O analisador de lista é manual porque a vírgula é um caractere permitido dentro de uma tag. Dividir
o texto pela vírgula quebraria tags válidas.

**Cabeçalhos grandes demais.** Cabeçalhos que passam do limite do Tomcat (8 KB no total) são recusados
pelo parser HTTP antes de o Spring existir, em qualquer rota. Quando este documento foi escrito, a
resposta era uma página HTML mínima, sem Problem Details. A campanha adversarial (`SEC-03`) corrigiu:
hoje é `400 request.rejected`, com os cabeçalhos de segurança da API
(`ContainerLevelRejectionIntegrationTest`).

## 7. O que mudou na revisão contra as RFCs

| Antes | Agora | Motivo |
|---|---|---|
| Lista ou linhas repetidas → `400` | Avaliadas como a RFC 9110 define | Lista é sintaxe válida (seção 13.1.1); linhas repetidas são uma lista (seção 5.3) |
| `If-Match` lido antes da permissão (`428` ou `412` para quem receberia `403`) | Avaliado pelo caso de uso depois das verificações normais | A seção 13.2.1 manda ignorar precondições quando a resposta sem elas não seria `2xx` nem `412` |
| `ETag` só com a versão (`"3"`) | Versão e papel de quem lê (`"3.owner"`) | O corpo mostra o papel; a seção 8.8.1 exige que o validador forte mude junto |
| Mesma mensagem para ausente e `*` | Mesma regra, orientação própria para `*` | A RFC 6585 pede que o `428` explique como reenviar |

**Impacto para clientes.** Tags emitidas antes no formato `"3"` passam a receber `412`, e o cliente
relê o recurso. Clientes que enviavam lista recebiam `400` e passam a ter a lista avaliada.
Nenhuma tela consumia esses recursos na data da mudança, então ninguém dependia do formato antigo.

## 8. Como o frontend reage

| Resposta | Comportamento esperado |
|---|---|
| `200` | Guardar o novo `ETag` para a próxima alteração |
| `412` | Recarregar o recurso, mostrar o valor atual e deixar a pessoa decidir se reaplica a mudança |
| `428` ou `400` | Defeito do cliente: a tela sempre envia o `ETag` lido; registrar e recarregar |
| `403` ou `404` | A pessoa perdeu a permissão ou a associação: atualizar a tela a partir da sessão |
