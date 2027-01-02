# Proteção da borda HTTP: limitação de taxa, limite de corpo e headers (`SEC-02`)

> **English summary.** Every HTTP surface is rate limited in two stages (ADR-019). Before
> authentication, each client address has a generous budget that bounds what it can make the
> application spend on authentication itself. After authentication, each kind of caller has its own
> budget: anonymous callers by address, people by the issuer and subject of their ID token, service
> principals by the issuer and subject of their token. The sensitive flows (sign-in start,
> organization creation, invitation creation and acceptance, purchase) have stricter budgets, charged
> first.
> Keys are never the organization, so one organization cannot slow down another. Exceeding a budget
> answers `429 request.rate_limited` with `Retry-After`. Bodies above 64 KB answer `413
> request.body_too_large`, declared or chunked. Every answer carries the security headers of a JSON
> API. Counters live in the memory of the single P0 instance: they do not survive a restart, are not
> shared between instances, and see the proxy's address behind a reverse proxy (section 9).

**Estado:** `SEC-02` integrado e aprovado em 2026-12-26. Decisão de desenho:
[ADR-019](../adr/ADR-019-http-rate-limiting.md), aceito para uma instância, com revisão obrigatória
antes de escalar horizontalmente.

## 1. Quem é contado, e por quê

| Estágio | Limite | Chave | O que protege |
|---|---|---|---|
| Antes da autenticação | `client-address` | Endereço do cliente (par TCP) | O custo da própria autenticação: verificação de assinatura de tokens (inclusive forjados), leitura de sessão, redirecionamento de login |
| Depois da autenticação | `anonymous` | Endereço | Probes, início e retorno de login, recusas `401` e as notificações do provedor de pagamento, que não têm sessão nem token (`PAY-05`). O orquestrador sonda a cada poucos segundos, bem abaixo do limite |
| | `person` | Issuer e subject do ID token guardado na sessão | Tudo o que uma pessoa faz pela API do navegador |
| | `service-principal` | Issuer e subject do token de integração validado | Tudo o que um cliente de integração faz pela API de integração |
| Fluxos sensíveis, cobrados antes do limite geral | `sign-in` | Endereço | Cada início de login cria uma sessão no servidor |
| | `organization-creation` | Pessoa | Nada mais limita quantas organizações uma pessoa cria; cada criação também sonda o espaço global de slugs |
| | `invitation-creation` | Pessoa | Volume de convites (e, no futuro, de e-mails) |
| | `invitation-acceptance` | Pessoa | Tentativas de adivinhar tokens de convite |
| | `payment-creation` | Pessoa | Contratações (`PAY-03`). Cada uma pode virar até duas chamadas ao provedor, a consulta de uma cobrança aberta por outro meio e a criação da nova, e uma contratação em massa é o jeito de testar cartões roubados. A tentativa recusada também conta: quem insiste em trocar de meio enquanto o Pix não vence gasta o mesmo limite |
| | `card-authentication` | Pessoa | Autenticações de cartão abertas (`PAY-09`). Cada uma é uma chamada ao provedor em nome da conta, e não deixa nada gravado que limite a próxima |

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

## 2. Valores e justificativa

Rajada = requisições admitidas de uma vez por um chamador ocioso; depois, a taxa sustentada. A
recalibração usa a métrica de recusas por limite (`OBS-02`). **Um limite nunca é elevado para um
teste ou laboratório passar.**

| Limite | Rajada | Sustentado | Por quê |
|---|---|---|---|
| `client-address` | 200 | 100/s | Várias pessoas podem dividir um endereço (NAT), e a meta de carga do projeto (50 req/s) pode vir de uma só origem. O dobro dá folga e ainda limita a verificação de tokens forjados por endereço |
| `anonymous` | 60 | 120/min | Probes a cada poucos segundos; uma pessoa faz login poucas vezes por dia |
| `sign-in` | 30 | 30/min | Um escritório atrás de um endereço consegue fazer login no início do dia; um script não acumula sessões |
| `person` | 300 | 1.200/min (20/s) | Uma página que carrega dispara algumas requisições juntas; 20/s sustentados são cerca de vinte vezes o que uma pessoa produz usando o produto |
| `service-principal` | 300 | 3.000/min (50/s) | Integrações mandam fluxos contínuos (sincronização mensal, por exemplo), então a taxa é maior que a de uma pessoa |
| `organization-creation` | 5 | 10/h (uma a cada 6 min) | Um cliente cria uma; um consultor montando pilotos cria algumas em sequência. Cada organização é permanente e cada tentativa sonda o espaço global de slugs. Um script obtém no máximo 15 na primeira hora e 245 em 24 h |
| `invitation-creation` | 30 | 100/h | Convidar uma equipe inteira de uma vez cabe na rajada |
| `invitation-acceptance` | 10 | 20/min | Uma pessoa aceita um convite por vez |
| `payment-creation` | 5 | 20/h (uma a cada 3 min) | Uma organização contrata no máximo uma vez em 30 dias. A rajada cobre quem tenta os três meios depois de recusas; o sustentado não serve a um programa que testa cartões. Vale para a pessoa em todas as organizações dela |
| `card-authentication` | 10 | 40/h | O dobro das contratações: uma compra por débito gasta uma, e a que venceu ou falhou pede outra. A tela não pode ficar sem autenticação enquanto ainda há compra a fazer |

**Evidência para os demais valores.** Na medição de carga (`VAL-02`), quatro pessoas a 12,5 req/s
cada, a partir de um só endereço a 50 req/s, não tiveram nenhuma recusa em 64.897 requisições. É
mais do que uma pessoa produz usando o produto, então `person` e `client-address` não atrapalham o
uso legítimo. Os valores de `anonymous`, `sign-in`, `service-principal`, dos convites, das contratações e das autenticações de cartão não têm
evidência de uso real, só o raciocínio da tabela e o laboratório de abuso.

**Correção de 2026-12-26.** `organization-creation` chegou a ser 30 de rajada e 60/h, porque os
laboratórios criavam organizações com a mesma pessoa de demonstração e esgotavam o valor menor.
Era ajustar a produção ao teste. O limite voltou ao que o produto precisa, e cada laboratório passou a
criar as próprias pessoas no realm local e a apagá-las no fim
(`scripts/lib/laboratory-identities.sh`).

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
- **Um corpo `multipart` é um corpo como outro qualquer.** Nenhuma operação recebe arquivos, então a leitura de
  `multipart` pelo container fica desligada (`spring.servlet.multipart.enabled: false`). Com o padrão do framework, ele
  era gravado em disco antes de a aplicação olhar para ele, até 10 MB por requisição e sem passar por este limite, em
  qualquer endereço aberto; e um sem `boundary` respondia `500`. Corrigido no `PAY-05`. Uma operação que receba
  arquivos (importação de CSV, no P1) precisa trazer o próprio limite antes de religar isso.
- **Profundidade de JSON:** o limite de aninhamento do parser (Jackson) recusa 2.000 níveis como
  corpo malformado (`400 request.malformed_body`) dentro dos 64 KB
  (`deeplyNestedJsonIsRefusedAsMalformed`).
- Cabeçalhos e formulários continuam limitados pelo Tomcat (8 KB de cabeçalho por padrão). Acima do
  limite de cabeçalho, a resposta é `400` com `request.rejected`, no formato de erro da API
  (`ContainerLevelRejectionIntegrationTest`).

## 5. Headers de segurança

Em toda resposta, de todas as cadeias, sucesso ou recusa. As exceções são a CSP das páginas, inclusive
as de erro, e o cache das páginas e dos arquivos da interface, que têm valores próprios (seção 7):

| Header | Valor | Por quê |
|---|---|---|
| `Content-Security-Policy` | `default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'` | São respostas em JSON, redirecionamentos ou erros. Nada carrega, executa, enquadra ou envia, nem se um navegador for induzido a renderizar a resposta |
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

**Entregue antes, com as páginas (`WEB-01`, 2026-12-27):** a CSP das páginas da interface
(`default-src 'none'`, scripts, estilos, fontes e imagens só do mesmo origin, sem inline e sem
`eval`), o cache e o `Content-Type` dos estáticos, e a regra de limite para eles: páginas e
arquivos consomem só o limite por endereço de rede (100 por segundo, rajada de 200) e não o limite
anônimo, que um único carregamento de página esgotaria
([interface web](../architecture/WEB_FRONTEND.md), seção 4).

O que continua para o `WEB-11`:

- a política definitiva do débito com 3DS na rota de checkout, que depende de `GOV-22`. A do cartão de
  crédito foi entregue no `WEB-09` (`GOV-20`);
- `Permissions-Policy` e `Cross-Origin-Opener-Policy`, que só têm efeito em documentos;
- revisão de segurança e de acessibilidade do conjunto de telas.

A CSP de API desta entrega continua valendo para todas as rotas de API, ao lado da CSP das páginas.

## 8. Provas

| Prova | Onde | Resultado |
|---|---|---|
| Aritmética do bucket, relógio que volta, recuperação, 64 threads disputando 10 fichas | `TokenBucketTest` (5) | Exatamente 10 admitidas; nenhum token gasto duas vezes; tempo anterior não cria ficha |
| Chaves independentes, recuperação pelo tempo informado, limite de memória | `RateLimiterTest` (4) | Chave nova recusada com o mapa cheio de chamadores drenados; buckets cheios descartados depois |
| Classificação dos chamadores, `X-Forwarded-For` ignorado, ordem dos fluxos sensíveis, rotas conferidas contra o contrato publicado | `RateLimitPolicyTest` (10) | Inclui os dez contadores de recusa existindo em zero antes da primeira recusa |
| `Retry-After` arredondado para cima | `RequestRateLimitedExceptionTest` | — |
| Onze cenários em HTTP real, com limites pequenos | `RateLimitHttpIntegrationTest` (11) | Anônimo recusado e readmitido exatamente após o `Retry-After`; pessoa de A esgotada sem afetar B; service principal; 60 tokens forjados recusados como `401` e o seguinte como `429`; quem navega recebe uma página na recusa; páginas e arquivos da interface limitados só pelo endereço; aceite de convite, contratação do PRO e autenticação de cartão com orçamento próprio, sem gastar o geral; início de login recusado sem criar sessão; 20 requisições simultâneas com 4 fichas: exatamente 4 admitidas |
| **Os valores de produção**, lidos do `application.yaml` empacotado, não copiados | `ProductionRateLimitsIntegrationTest` (5) | Os dez valores conferidos; 5 organizações criadas e a 6ª recusada; `Retry-After` de até 360 s, recusa 5 s antes do prazo e aceite no prazo com a mesma chave de idempotência; volta uma ficha, não a rajada; 15 criações na primeira hora de quem não para de tentar; 12 criações simultâneas: exatamente 5 admitidas; outra pessoa mantém as 5 dela |
| Limite de corpo | `RequestBodyLimitHttpIntegrationTest` (8) | `413` antes da autenticação; corpo de exatamente 64 KB lido; chunked acima do limite `413`; chunked dentro do limite processado; 2.000 níveis de JSON `400`; `multipart` acima do limite `413`, e sem `boundary` a resposta normal da rota, em vez de `500` |
| Headers em todas as cadeias | `HttpSecurityIntegrationTest` (4 superfícies) | — |
| Contrato | `openapi/nexus-api.yaml` | `429` com `Retry-After` nas 41 operações; `413` nas 10 com corpo (eram 34 e 9 no `SEC-02`) |
| Mutações | Cinco, cada uma revertida | Marcador compartilhado entre os dois filtros da cadeia de integração; pessoa contada por endereço; orçamento geral antes do sensível; corpo chunked sem contagem; sessão de login pendente sem timeout curto. Todas reprovadas |
| Runtime com o Keycloak real e os limites de produção | `scripts/http-abuse-protection-demo.sh` | Headers nas quatro superfícies; `413` anônimo; 5 organizações criadas e a 6ª recusada com cerca de 6 min de espera, sem afetar outra pessoa; enxurrada de 600 requisições de uma pessoa: 304 admitidas e 296 recusadas, enquanto outra pessoa é admitida no mesmo instante; service principal limitado; probes limitados por endereço; início de login recusado sem cookie; 1.500 tokens forjados: 1.252 recusados antes da verificação; aplicação saudável depois |

## 9. Limites conhecidos

| Situação | O que acontece | O que fazer |
|---|---|---|
| **Mais de uma instância** | Cada uma conta sozinha: com N instâncias, o limite efetivo é até N vezes o configurado (com 3, até 15 organizações de uma vez) | **Revisão obrigatória do ADR-019 antes de escalar.** Até lá, uma instância |
| **Reinício da aplicação** | Os contadores zeram e todos recebem a rajada inteira de novo. Cada reinício concede a uma pessoa até mais 5 organizações | Aceito para uma instância. Quem provoca reinícios em série aparece em `NexusRestartLoop` |
| **Proxy reverso** | Sem configuração, todos chegam com o endereço do proxy e dividem `client-address`, `anonymous` e `sign-in`: poucos usuários bastam para recusar os outros, e requisições de um estranho podem recusar as notificações do provedor de pagamento, que são o único caminho automático para uma cobrança cuja criação ficou sem resposta. Os limites por identidade não mudam | Antes de pôr um proxy, configurar os cabeçalhos encaminhados (seção 1) e exercitar. Nunca aceitar `X-Forwarded-For` de um par que não seja o proxy |
| **Várias contas da mesma pessoa** | O limite é por identidade: quem registra dez contas tem dez orçamentos | O cadastro é do provedor de identidade; o limite `sign-in` por endereço freia o uso em massa |
