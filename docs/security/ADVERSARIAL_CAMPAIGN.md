# Campanha adversarial do backend (`SEC-03`)

> **English summary.** A black-box campaign against the running Compose environment attacked the
> identity provider, the integration API, the browser session, tenant isolation, input handling and
> the HTTP transport: 49 attacks, 63 checks, all reproducible with
> `scripts/adversarial-campaign.sh`. It found two defects, both fixed in the same delivery and
> proven by tests and mutations: requests Tomcat refuses while reading them (oversized header block,
> encoded slash) were answered with an HTML page without security headers, and a JSON body that
> repeats a member was silently read with its last value. Six observations are recorded and
> accepted or handed over. Browser-side attacks on the future pages belong to `WEB-12`.

**Executada em 2026-12-26** sobre a pilha do Compose, com o conjunto core e o profile
`observability`, as imagens desta entrega e o realm endurecido (`L3`).

## 1. Escopo e método

| Item | Valor |
|---|---|
| Alvo | Backend em execução (`http://localhost:8080`) e o realm `nexus` do Keycloak (`:8081`) |
| Abordagem | Caixa-preta, por HTTP, como um atacante com credenciais de pessoas e de um client de integração reais do laboratório. Sem acesso ao banco nem ao código durante os ataques |
| Identidades | `ana`, `bruno` e `carla` (pessoas sintéticas, organizações próprias), o client `nexus-integration-sample` (sem vínculo com nenhuma organização) e um usuário descartável do provedor, bloqueado de propósito e apagado no fim |
| Reprodução | `scripts/adversarial-campaign.sh` (ver o cabeçalho do script). Cada verificação tem o identificador `ADV-nn` desta página |
| Fora do escopo | Páginas do frontend: renderização de conteúdo, CSP de páginas, clickjacking, armazenamento de tokens no navegador (`NFR-SEC-03`) e jornadas E2E. Ficam com o `WEB-11` e o `WEB-12`. Pagamentos e webhooks ficam com o `PAY`. Ataques volumétricos ficam com o laboratório de abuso (`SEC-02`) e com o `VAL-02` |

A campanha complementa as suítes automáticas, que continuam sendo o gate:

- isolamento entre organizações em PostgreSQL real (`ISO-05`);
- matriz de autorização (`ACC-05`);
- abuso HTTP (`SEC-02`).

A campanha ataca a aplicação montada, com o provedor de identidade de verdade, o que as suítes não
fazem.

## 2. Resultado

**63 verificações, 49 ataques, 0 falhas** na imagem desta entrega.

**Prova de antes e depois:** a mesma campanha contra a imagem da `main` (`2f80029`) falha em exatamente
4 verificações, as dos dois achados abaixo: ADV-36, ADV-43 (duas) e ADV-44.

| Categoria | Ataques | O que é provado |
|---|---|---|
| Provedor de identidade (`L3`) | ADV-01 a ADV-10 | Política de senha, bloqueio por força bruta, rotação de refresh token e eventos ativos. PKCE obrigatório; nenhum refresh token emitido para o BFF. Redirect não registrado, fluxo implícito e password grant recusados |
| API de integração | ADV-11 a ADV-18 | Token sem assinatura (`alg: none`), assinatura real sobre outro payload e token na query string são recusados. Escopo errado recebe `insufficient_scope`. Sem eco de `Host` hostil; sem metadados RFC 9728 (`SEC-05`) |
| Sessão do navegador | ADV-19 a ADV-27 | Cookie `HttpOnly`, `Secure` e `SameSite=Lax`, com id trocado no login (sem fixação). O redirect de login ignora parâmetros do chamador. Sem CSRF, ou com o CSRF de outra sessão, a mutação é recusada. Preflight de outra origem sem CORS. O cookie de sessão encerrada não autentica. Superfícies não se cruzam: cookie não vale na API de integração e bearer não vale no BFF |
| Isolamento entre organizações | ADV-16, ADV-28 a ADV-31 | Organização alheia responde igual a uma inexistente (`404 tenant.not_found`, sem oráculo de existência), inclusive para service principal sem vínculo. Escrita alheia é recusada e não altera nada. Projeto de B sob a rota de A não é encontrado |
| Entrada | ADV-32 a ADV-42 | SQL em slug, nome e cursor sem efeito; marcação devolvida como texto JSON com `nosniff` e CSP sem script; campos não atribuíveis ignorados; membros repetidos e aninhamento profundo recusados; `Content-Type` errado, página fora do limite e `If-Match` forjado recusados. Token de convite adivinhado e malformado recebem a mesma resposta |
| Transporte e contrato de erro | ADV-43 a ADV-49 | Barra codificada, cabeçalhos acima do limite, segmentos `..` e parâmetros de caminho são recusados no formato de erro da API. `TRACE` e override de método também são recusados. Os endpoints do Actuator respondem como um caminho desconhecido; não há cabeçalho `Server` nem stack trace |

## 3. Achados e correções

| ID | Severidade | Achado | Correção | Prova |
|---|---|---|---|---|
| F-01 | Baixa | O Tomcat recusa sozinho certos pedidos enquanto ainda os lê: cabeçalhos acima de 8 KB e barra codificada (`%2F`) no caminho. Esses pedidos recebiam a página HTML padrão do Tomcat, sem `Content-Security-Policy`, `X-Content-Type-Options` nem os demais cabeçalhos da API, fora do contrato de erro (RFC 9457). Sem versão do servidor e sem eco de entrada, por isso a severidade baixa | `ContainerProblemReportValve` substitui o relatório de erro do host do Tomcat. Escreve o mesmo problema que a aplicação escreve para um status sem exceção (`400 request.rejected`), com `correlationId` e os cabeçalhos de `ApiResponseHeaders`, e registra e conta a recusa como qualquer outro problema | `ContainerLevelRejectionIntegrationTest`: contrato, cabeçalhos, métrica e guarda contra divergência entre os cabeçalhos do valve e os das cadeias. Mutações M1 (valve não instalado), M3 (cabeçalho divergente) e M4 (valve sem cabeçalhos) mortas. ADV-43 e ADV-44 |
| F-02 | Baixa | Um corpo JSON que repete um membro (`{"name":"a","name":"b"}`) era aceito com o último valor. Um proxy ou biblioteca que lê o primeiro valor agiria sobre outro documento (diferença entre parsers) | `spring.jackson.read.strict-duplicate-detection: true`: o corpo é recusado com `400 request.malformed_body` | `ProblemDetailsIntegrationTest.aBodyThatRepeatsAMemberIsABadRequest`. Mutação M2 (detecção desligada) morta. ADV-36 |

## 4. Observações (sem defeito, registradas)

| ID | Observação | Decisão |
|---|---|---|
| O-01 | Campos desconhecidos no corpo são ignorados, não recusados (`id`, `tenantId`, `createdBy`, `status` enviados na criação de projeto não têm efeito, ADV-35) | Aceita: os DTOs de entrada só têm os campos atribuíveis, então não há atribuição em massa. Recusar campos desconhecidos quebraria clientes tolerantes sem ganho de segurança |
| O-02 | Um número em um campo de texto é convertido para texto (`{"name":123}` cria o nome `"123"`) | Aceita: a validação de domínio continua valendo sobre o texto. Endurecer a conversão de tipos é mudança de contrato para todos os clientes; fica para a revisão do contrato com o frontend, se ele pedir |
| O-03 | Marcação (`<img onerror=...>`) é guardada e devolvida como texto | Correto para uma API JSON (ADV-34). Escapar na renderização é obrigação do frontend (`WEB`, `guidelines_frontend.md`) |
| O-04 | A criação de projeto e de tarefa ignora `Idempotency-Key`: o contrato só o declara na criação de organização (e, no futuro, de cobrança). Um clique duplo cria dois projetos e consome quota duas vezes | Fora do escopo desta entrega. O `FR-API-05` trata `Idempotency-Key` como contrato padrão; estender às demais criações é decisão de produto, registrada para o planejamento do frontend |
| O-05 | A regra `notUsername` do Keycloak recusa a senha **igual** ao nome de usuário, não a que o contém (verificado em runtime, ADV-03) | Documentado em [endurecimento do provedor](IDENTITY_PROVIDER_HARDENING.md). Uma lista de senhas proibidas exige arquivo no realm e fica para um provedor de produção |
| O-06 | O bloqueio temporário por força bruta deixa um atacante bloquear a conta de outra pessoa enviando senhas erradas | Aceito: o bloqueio é temporário (60 s crescendo até 15 min) e nunca permanente, para não virar negação de serviço definitiva. Limitar por endereço no provedor exige um proxy à frente do Keycloak, inexistente no laboratório |

## 5. O que fica para o `WEB-12`

Ataques que dependem das páginas:

- XSS armazenado renderizado;
- CSP das páginas e do checkout;
- clickjacking;
- tokens em `localStorage`;
- CSRF por formulário de outra origem;
- jornada de login com o navegador real (Playwright).

O `SEC-03` só fecha com essa parte. O backend já entrega o que ela precisa:

- conteúdo devolvido como texto;
- CSP restritiva em toda resposta JSON;
- cookies `HttpOnly` e `SameSite`;
- CSRF por cabeçalho.
