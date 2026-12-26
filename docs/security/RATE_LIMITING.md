# Proteção da borda HTTP: limitação de taxa, limite de corpo e headers (`SEC-02`)

> **English summary.** Every HTTP surface is rate limited in two stages (ADR-019). Before
> authentication, each client address has a generous budget that bounds what it can make the
> application spend on authentication itself. After authentication, each kind of caller has its own
> budget: anonymous callers by address, people by the issuer and subject of their ID token, service
> principals by the issuer and subject of their token. The sensitive flows (sign-in start,
> organization creation, invitation creation and acceptance) have stricter budgets, charged first.
> Keys are never the organization, so one organization cannot slow down another. Exceeding a budget
> answers `429 request.rate_limited` with `Retry-After`. Bodies above 64 KB answer `413
> request.body_too_large`, declared or chunked. Every answer carries the security headers of a JSON
> API. Counters live in the memory of the single P0 instance; the values are hypotheses until the
> load test (`VAL-02`).

**Estado:** implementado na branch `feat/http-abuse-protection`, em revisão. Decisão de desenho:
[ADR-019](../adr/ADR-019-http-rate-limiting.md) (proposto).

## 1. Quem é contado, e por quê

| Estágio | Limite | Chave | O que protege |
|---|---|---|---|
| Antes da autenticação | `client-address` | Endereço do cliente (par TCP) | O custo da própria autenticação: verificação de assinatura de tokens (inclusive forjados), leitura de sessão, redirecionamento de login |
| Depois da autenticação | `anonymous` | Endereço | Probes, início e retorno de login, recusas `401`. O orquestrador sonda a cada poucos segundos, bem abaixo do limite |
| | `person` | Issuer e subject do ID token guardado na sessão | Tudo o que uma pessoa faz pela API do navegador |
| | `service-principal` | Issuer e subject do token de integração validado | Tudo o que um cliente de integração faz pela API de integração |
| Fluxos sensíveis, cobrados antes do limite geral | `sign-in` | Endereço | Cada início de login cria uma sessão no servidor |
| | `organization-creation` | Pessoa | Nada mais limita quantas organizações uma pessoa cria; cada criação também sonda o espaço global de slugs |
| | `invitation-creation` | Pessoa | Volume de convites (e, no futuro, de e-mails) |
| | `invitation-acceptance` | Pessoa | Tentativas de adivinhar tokens de convite |

**Isolamento entre organizações.** A chave nunca é a organização. Um limite por organização tirado
da rota deixaria um estranho gastar o orçamento de outra organização com requisições recusadas, o
que seria um ataque de negação de serviço entre tenants. Com a chave na identidade, a pessoa A que
esgota o próprio orçamento, mesmo mirando rotas da organização B, não reduz em nada o orçamento das
pessoas de B. O teste `aPersonExhaustingTheirBudgetDoesNotSlowDownAnotherOrganization` prova isso
em HTTP.

**Endereço do cliente.** É o par TCP que o container informa. Nenhum `X-Forwarded-For` é lido, porque
aceitá-lo sem um proxy conhecido deixaria qualquer cliente escolher a própria chave
(`aForwardingHeaderDoesNotChooseTheKey`). Atrás de um proxy reverso, todas as requisições chegariam
com o endereço do proxy. Nesse caso, a implantação liga o suporte do container a cabeçalhos
encaminhados (`server.forward-headers-strategy=native`) e declara o endereço do proxy como confiável
(`server.tomcat.remoteip.internal-proxies`). Não existe proxy no ambiente do P0, então essa
configuração está descrita, mas não foi exercitada.

## 2. Valores iniciais e justificativa

Rajada = requisições admitidas de uma vez por um chamador ocioso; depois, a taxa sustentada.
Todos são hipóteses até a medição do `VAL-02`; a recalibração usa as métricas do `OBS-02`.

| Limite | Rajada | Sustentado | Por quê |
|---|---|---|---|
| `client-address` | 200 | 100/s | Várias pessoas podem dividir um endereço (NAT), e a meta de carga do projeto (50 req/s) pode vir de uma só origem. O dobro dá folga e ainda limita a verificação de tokens forjados por endereço |
| `anonymous` | 60 | 120/min | Probes a cada poucos segundos; uma pessoa faz login poucas vezes por dia |
| `sign-in` | 30 | 30/min | Um escritório atrás de um endereço consegue fazer login no início do dia; um script não acumula sessões |
| `person` | 300 | 1.200/min (20/s) | Uma página que carrega dispara algumas requisições juntas; 20/s sustentados são cerca de vinte vezes o que uma pessoa produz usando o produto |
| `service-principal` | 300 | 3.000/min (50/s) | Integrações mandam fluxos contínuos (sincronização mensal, por exemplo), então a taxa é maior que a de uma pessoa |
| `organization-creation` | 30 | 60/h | Um cliente cria uma ou poucas; uma demonstração ou implantação piloto cria uma dúzia em minutos (os laboratórios criam cerca de 15 com uma pessoa). Uma por minuto sustentada ainda contém criação em massa e enumeração de slugs |
| `invitation-creation` | 30 | 100/h | Convidar uma equipe inteira de uma vez cabe na rajada |
| `invitation-acceptance` | 10 | 20/min | Uma pessoa aceita um convite por vez |

**Calibração já feita em runtime.** Com o primeiro valor de `organization-creation` (10 por hora),
três laboratórios falharam em sequência, porque todos criam organizações com a mesma pessoa de
demonstração. O limite disparou como esperado, mas era estrito demais para uma implantação assistida,
então foi ajustado para o valor da tabela. Com ele, smoke e os 9 laboratórios passam em sequência.

**Memória.** `max-tracked-keys: 50000` por limite, cerca de 100 bytes por chave, ou seja, poucos MB.
Com o mapa cheio, os buckets cheios (equivalentes a inexistentes) são descartados no máximo uma vez
por segundo. Se continuar cheio, uma chave nova é recusada, e um chamador limitado nunca é despejado.

## 3. Resposta ao chamador

```http
HTTP/1.1 429 Too Many Requests
Retry-After: 12
Content-Type: application/problem+json

{"type":"/problems/too-many-requests","title":"Too many requests","status":429,
 "detail":"Too many requests. Retry after the number of seconds in the Retry-After header.",
 "instance":"/app/api/v1/organizations","code":"request.rate_limited","correlationId":"…"}
```

- `Retry-After` é inteiro, arredondado para cima, nunca menor que 1: quem espera esse tempo é
  admitido (`aRefusedCallerIsAdmittedAfterTheAdvertisedWait`, `RequestRateLimitedExceptionTest`).
- A resposta não diz qual limite nem qual chave foi contada.
- O cliente repete com espera exponencial e jitter a partir do valor recebido. O frontend mostra
  uma mensagem genérica com o `correlationId` (`guidelines_frontend.md`).
- A recusa é registrada no log pelo `ProblemLogger`, com código e correlation id, sem endereço nem
  identidade.

## 4. Limite de corpo

- **64 KB** (`nexus.security.request-body-limit`). O maior corpo que a API ainda lê é uma tarefa ou
  um projeto com descrição de 8.000 caracteres: o limite bruto antes da normalização, para que o
  domínio responda com o próprio código (o domínio aceita 2.000). São até 32 KB em UTF-8, até 48 KB
  se todos os caracteres precisassem de escape em JSON.
- Com `Content-Length` declarado acima do limite, a recusa (`413 request.body_too_large`) acontece
  antes das cadeias de segurança, até para um anônimo.
- Sem tamanho declarado (chunked), o corpo é lido por um stream que conta os bytes e falha ao passar
  do limite, com a mesma resposta. A aplicação nunca acumula mais que o limite mais uma leitura.
- **Profundidade de JSON:** o limite de aninhamento do parser (Jackson) recusa 2.000 níveis como
  corpo malformado (`400 request.malformed_body`) dentro dos 64 KB
  (`deeplyNestedJsonIsRefusedAsMalformed`).
- Cabeçalhos e formulários continuam limitados pelo Tomcat (8 KB de cabeçalho por padrão; `431` com
  `request.rejected`).

## 5. Headers de segurança

Em toda resposta, de todas as cadeias, sucesso ou recusa:

| Header | Valor | Por quê |
|---|---|---|
| `Content-Security-Policy` | `default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'` | Toda resposta de hoje é JSON, redirecionamento ou erro, nunca uma página. Nada carrega, executa, enquadra ou envia, nem se um navegador for induzido a renderizar a resposta |
| `Referrer-Policy` | `no-referrer` | Nenhum endereço da aplicação, que pode levar o id de uma organização ou de um projeto, vaza para outro site |
| `Cross-Origin-Resource-Policy` | `same-origin` | Outro site não carrega estes JSON como recurso da própria página (leituras cross-origin, Spectre) |
| `X-Content-Type-Options` | `nosniff` | Padrão do framework, mantido |
| `X-Frame-Options` | `DENY` | Padrão do framework, mantido |
| `Cache-Control` | `no-store` (e equivalentes) | Padrão do framework, mantido |
| `Strict-Transport-Security` | Só em requisição que chegou por HTTPS | O TLS termina antes da aplicação. Em produção, o HSTS vem do proxy ou do suporte a cabeçalhos encaminhados |

## 6. Sessões de login não concluído

Iniciar um login cria uma sessão no servidor antes de qualquer autenticação. Até aqui, essa sessão
vivia pelo timeout do container (8 h), porque o limite de inatividade só valia para sessões
autenticadas. Cada início abandonado ou automatizado segurava memória por oito horas. Agora uma
sessão que só guarda um login pendente expira após o limite de inatividade (30 min). O login bem
sucedido restaura o timeout do container, dentro do qual o filtro de ciclo de vida aplica os limites
de inatividade e absoluto (`PendingLoginSessionIntegrationTest`, com o timeout lido do próprio
Tomcat; mutação reprovada). O limite `sign-in` limita quantas sessões dessas um endereço cria no
meio-tempo.

## 7. O que fica para o `WEB-11`

O que depende dos arquivos estáticos e do checkout, e por isso não existe ainda:

- CSP das páginas do frontend (scripts e estilos do mesmo origin, sem inline) e a política dedicada
  e mínima da rota de checkout (`GOV-20`), que precisa carregar o SDK do PagBank;
- `Permissions-Policy` e `Cross-Origin-Opener-Policy`, que só têm efeito em documentos;
- cache e `Content-Type` dos estáticos;
- revisão de acessibilidade.

A CSP de API desta entrega continua valendo para todas as rotas de API quando as páginas chegarem.

## 8. Provas

| Prova | Onde | Resultado |
|---|---|---|
| Aritmética do bucket, relógio que volta, recuperação, 64 threads disputando 10 fichas | `TokenBucketTest` (5) | Exatamente 10 admitidas; nenhum token gasto duas vezes; tempo anterior não cria ficha |
| Chaves independentes, recuperação pelo tempo informado, limite de memória | `RateLimiterTest` (4) | Chave nova recusada com o mapa cheio de chamadores drenados; buckets cheios descartados depois |
| Classificação dos chamadores, `X-Forwarded-For` ignorado, ordem dos fluxos sensíveis, rotas conferidas contra o contrato publicado | `RateLimitPolicyTest` (9) | — |
| `Retry-After` arredondado para cima | `RequestRateLimitedExceptionTest` | — |
| Sete cenários em HTTP real, com limites pequenos | `RateLimitHttpIntegrationTest` (7) | Anônimo recusado e readmitido exatamente após o `Retry-After`; pessoa de A esgotada sem afetar B; service principal; 60 tokens forjados recusados como `401` e o seguinte como `429`; aceite de convite com orçamento próprio, sem gastar o geral; início de login recusado sem criar sessão; 20 requisições simultâneas com 4 fichas: exatamente 4 admitidas |
| Limite de corpo | `RequestBodyLimitHttpIntegrationTest` (5) | `413` antes da autenticação; corpo de exatamente 64 KB lido; chunked acima do limite `413`; chunked dentro do limite processado; 2.000 níveis de JSON `400` |
| Headers em todas as cadeias | `HttpSecurityIntegrationTest` (4 superfícies) | — |
| Contrato | `openapi/nexus-api.yaml` | `429` com `Retry-After` nas 34 operações; `413` nas 9 com corpo; nenhuma resposta existente alterada |
| Mutações | Cinco, cada uma revertida | Marcador compartilhado entre os dois filtros da cadeia de integração; pessoa contada por endereço; orçamento geral antes do sensível; corpo chunked sem contagem; sessão de login pendente sem timeout curto. Todas reprovadas |
| Runtime com o Keycloak real e os limites de produção | `scripts/http-abuse-protection-demo.sh` | Headers nas quatro superfícies; `413` anônimo; enxurrada de 600 requisições de uma pessoa: 304 admitidas e 296 recusadas, enquanto outra pessoa é admitida no mesmo instante; service principal limitado; probes limitados por endereço; início de login recusado sem cookie; 1.500 tokens forjados: 1.252 recusados antes da verificação; aplicação saudável depois |

## 9. Limites conhecidos

- **Contadores por instância**, perdidos no reinício. Com várias instâncias, cada uma limita sozinha
  (ADR-019).
- **Valores não medidos sob carga.** Dependem do `VAL-02`.
- **Sem métrica de recusas.** Hoje a recusa aparece só no log; a métrica por limite (sem chave nem
  tenant) entra com o `OBS-02`, junto com o runbook de noisy neighbor.
