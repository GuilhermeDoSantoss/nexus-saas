# Endurecimento do provedor de identidade (`L3`)

> **English summary.** The local Keycloak realm (`infra/keycloak/realm/nexus-realm.json`) no longer
> relies on defaults for the settings that protect accounts and tokens: a length-based password
> policy, explicit temporary brute-force lockout after 10 failures, single-use refresh tokens, no
> refresh token at all for the BFF (it never refreshes), and login and admin events. Each setting is
> verified in runtime by the adversarial campaign (ADV-01 to ADV-10).

**Aplicado em 2026-12-26.** O realm é de laboratório (`start-dev`, banco em memória, HTTP), mas as
regras abaixo são as que um realm de produção herda.

## 1. Configurações

| Configuração | Valor | Por quê | Antes |
|---|---|---|---|
| `passwordPolicy` | `length(12) and maxLength(128) and notUsername and notEmail and passwordHistory(5)` | Comprimento acima de composição, como recomenda o NIST SP 800-63B: no mínimo 12 caracteres, sem exigir símbolos. O máximo de 128 permite frases-senha e limita o custo do hash. Recusa senha igual ao usuário ou ao e-mail (a regra do Keycloak compara igualdade, não "contém", conforme verificado em runtime). Não deixa reutilizar as últimas 5 | Sem política |
| `bruteForceProtected`, `permanentLockout`, `failureFactor` | `true`, `false`, `10` | Bloqueio **temporário** depois de 10 falhas: 60 s (`waitIncrementSeconds`), crescendo até 15 min (`maxFailureWaitSeconds`). As falhas são contadas em 12 h (`maxDeltaTimeSeconds`). Duas falhas em menos de 1 s bloqueiam por 60 s (`quickLoginCheckMilliSeconds`, `minimumQuickLoginWaitSeconds`). Nunca permanente: um bloqueio definitivo daria a qualquer um o poder de desativar contas alheias | Ativo, com o padrão de 30 falhas e os demais valores implícitos |
| `revokeRefreshToken`, `refreshTokenMaxReuse` | `true`, `0` | Refresh token de uso único (rotação): a reapresentação de um token já usado é recusada. Defesa em profundidade para qualquer client que use refresh tokens | Reutilizável |
| Client `nexus-bff`: `use.refresh.tokens` | `false` | O BFF nunca renova o access token: a sessão local expira (30 min de inatividade, 8 h no máximo) e a superfície do navegador autentica pela sessão, não pelo token. Um refresh token guardado na sessão só ampliaria o que um vazamento da sessão entrega | Emitido e guardado sem uso |
| `eventsEnabled`, `eventsExpiration` | `true`, 7 dias | Logins, falhas e bloqueios ficam consultáveis no provedor, para investigar força bruta ([diagnóstico de autenticação](../operations/runbooks/authentication-diagnosis.md)) | Desligado |
| `adminEventsEnabled`, `adminEventsDetailsEnabled` | `true`, `false` | Mudanças administrativas no realm são registradas, sem o corpo das representações (que pode conter credenciais) | Desligado |

Configurações que já estavam corretas e foram conferidas:

- `sslRequired: external`;
- auto-registro e redefinição de senha desligados;
- PKCE `S256` obrigatório no BFF: um pedido sem `code_challenge` é recusado (ADV-07);
- fluxo implícito e password grant desligados no BFF (ADV-09, ADV-10);
- um único redirect URI registrado (ADV-08);
- client de integração só com Client Credentials e `fullScopeAllowed: false`.

## 2. Validação

Todas as verificações rodam contra o Keycloak em execução, com a API de administração e um usuário
descartável, pela [campanha adversarial](ADVERSARIAL_CAMPAIGN.md):

| Verificação | Resultado (2026-12-26) |
|---|---|
| ADV-01: as configurações acima, lidas pela API de administração | Conferem |
| ADV-02 a ADV-04: senha de 9 caracteres e senha igual ao usuário recusadas (`400`); senha conforme aceita (`204`) | Conferem |
| ADV-05 e ADV-06: depois de 10 senhas erradas, a senha certa não faz login, e o provedor informa a conta como bloqueada | Conferem |
| ADV-07: troca do código de autorização do BFF devolve access token e **nenhum** refresh token; sem PKCE, o pedido é recusado | Conferem |
| Importação do realm do zero (`docker compose down --volumes` e subida) | `Realm 'nexus' imported`, sem erro |
| Smoke e laboratórios que fazem login | Smoke 34/34; observabilidade 16/16 |

## 3. Limites

- **Sem lista de senhas proibidas.** A regra `passwordBlacklist` exige um arquivo dentro do
  contêiner do Keycloak; fica para o provedor de produção.
- **Sem limite de taxa por endereço no provedor.** O limite de início de login do BFF (`SEC-02`)
  cobre só o lado da aplicação; o formulário do Keycloak é servido por ele mesmo.
- **Desafios que dependem de infraestrutura de produção:** HTTPS, MFA e e-mail de verificação.
  Ficam com o ambiente de produção, que não existe.
