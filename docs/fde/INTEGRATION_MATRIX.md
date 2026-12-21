# Integration Matrix

> **Summary (EN):** Matrix of the systems involved in the two simulated deployments — browser
> and BFF, Keycloak, PagBank sandbox, the services company's fictitious internal system over the
> M2M API, and future outbound webhooks (P1) — with direction, protocol, authentication, data
> exchanged, failure handling and priority. Provider-specific details are unverified.

> **Nota de simulação:** os sistemas de cliente citados (como o "SGC") são **fictícios**. A
> matriz descreve integrações **planejadas**; nenhuma foi implementada ou testada. Detalhes do
> PagBank não foram verificados nesta sessão e estão marcados como "a validar".

## 1. Visão geral

```mermaid
flowchart LR
    U[Usuários<br/>navegador] -- HTTPS, sessão --> BFF[Nexus BFF<br/>/app/api/v1]
    U -- redirecionamento OIDC --> KC[Keycloak]
    BFF -- OIDC, back-channel --> KC
    SGC[SGC fictício<br/>Vértice] -- Client Credentials --> KC
    SGC -- HTTPS, JWT Bearer --> API[Nexus API<br/>/api/v1]
    API -- valida JWT via JWKS --> KC
    BFF -- HTTPS --> PB[PagBank<br/>sandbox]
    U -- SDK do provedor no navegador --> PB
    PB -- notificação financeira --> WH[Nexus<br/>endpoint de notificações]
    WH -- consulta autenticada --> PB
    OUT[Nexus webhooks de saída<br/>P1] -. HMAC .-> SGC
```

## 2. Matriz

| # | Origem → destino | Finalidade | Protocolo | Autenticação e proteção | Dados trocados | Tratamento de falha | Organizações | Prioridade |
|---|---|---|---|---|---|---|---|---|
| I-01 | Navegador → Nexus BFF | Uso da aplicação por pessoas | HTTPS, JSON, mesmo origin | Sessão por cookie `HttpOnly`, `SameSite=Lax`, `Secure` em HTTPS; CSRF em mutações | Organizações, membros, projetos, tarefas, planos, pagamentos, auditoria | Erros em Problem Details; frontend trata `401` (reautenticar), `403`/`404`, `409`, `412`, `429` e `5xx` | Ambas | P0 |
| I-02 | Navegador ↔ Keycloak | Autenticação de pessoas | OIDC Authorization Code com PKCE | Credenciais informadas somente ao Keycloak | Código de autorização | Falha de login tratada pelo Keycloak; retorno com erro leva a tela de erro do Nexus | Ambas | P0 |
| I-03 | Nexus BFF → Keycloak | Troca do código por tokens; logout | OIDC (back-channel) | Client confidencial do BFF; segredo fora do repositório | Tokens mantidos no servidor, nunca expostos ao JavaScript | Indisponibilidade impede novos logins; sessões ativas seguem a política de sessão definida | Ambas | P0 |
| I-04 | SGC → Keycloak | Obter token de sistema | OAuth2 Client Credentials | Client `sgc-vertice` e segredo guardado no cofre do SGC | Access token com emissor, audiência, escopos e expiração | Repetir com backoff; alertar após falhas consecutivas | Vértice | P0 |
| I-05 | SGC → Nexus API | Criar tarefas e consultar projetos e tarefas | HTTPS, JSON, `/api/v1` | JWT Bearer: assinatura, expiração, emissor, audiência, escopos e vínculo do service principal com o tenant | Projetos (leitura, `projects:read`), tarefas (leitura, `tasks:read`; escrita pendente de aprovação, `tasks:write`) | Tabela de erros em [SOLUTION_DESIGN.md](SOLUTION_DESIGN.md#34-tratamento-de-erros-no-conector); em `POST` sem resposta, consultar antes de reenviar | Vértice | P0 |
| I-06 | Nexus API → Keycloak | Validar tokens de sistema | HTTPS (chaves públicas do emissor) | Chaves obtidas do emissor configurado | Chaves de assinatura | Chaves em cache; falha na obtenção nega as requisições (fail-closed) | Vértice | P0 |
| I-07 | Navegador → PagBank | Proteger dados de cartão e conduzir a autenticação 3DS | SDK do provedor no navegador | Mecanismo oficial do provedor, **a validar** | Dados de cartão (nunca enviados em claro ao Nexus); desafio 3DS | Recusa ou falha do desafio exibida ao usuário; oferecer outro método | Vértice (cartões) | P0 |
| I-08 | Nexus → PagBank | Criar cobranças (Pix, débito, crédito) e consultar seu estado | HTTPS, JSON, API de Pedidos em sandbox | Credencial de sandbox no servidor, fora do repositório; conforme documentação oficial, **a validar** | Valor em BRL definido pelo servidor, método, referência interna da cobrança | Timeout ou falha: cobrança fica a reconciliar por consulta antes de qualquer nova tentativa; nenhuma transação de banco aberta durante a chamada | Ambas | P0 |
| I-09 | PagBank → Nexus | Notificar mudança de estado da cobrança | HTTPS, endpoint isolado de notificações | Autenticidade verificada pelo mecanismo oficial do provedor, **a validar**; a notificação nunca ativa o plano sozinha | Identificador da cobrança no provedor e estado | Notificação inválida é rejeitada; duplicada ou fora de ordem é processada de forma idempotente; perda é coberta por reconciliação | Ambas | P0 |
| I-10 | Nexus → PagBank | Confirmar a cobrança antes de ativar o PRO | HTTPS, consulta autenticada | Credencial de sandbox | Referência, identificador, valor, moeda, estado | Divergência de valor, moeda ou referência impede a ativação e é registrada | Ambas | P0 |
| I-11 | Nexus → SGC | Notificar mudanças de tarefas e projetos | Webhooks de saída | HMAC, timestamp, identificador único do evento, proteção contra replay, allowlist de destino | Eventos de negócio do tenant | Retentativas, fila de mensagens mortas e auditoria de entregas | Vértice | P1 |
| I-12 | Pessoa → Nexus | Importar projetos e tarefas | Upload de CSV | Sessão + autorização por papel | Linhas de projetos e tarefas | Dry-run, relatório de linhas rejeitadas, validação de quota | Ambas | P1 |
| I-13 | Provedor de identidade corporativo ↔ Keycloak | Login único | Federação de identidade | Configuração por organização | Identidade federada | — | Vértice | P2 |

## 3. Pontos de atenção por integração

| Integração | Risco | Tratamento proposto |
|---|---|---|
| I-05 | Retentativa do SGC duplica tarefas | Consultar antes de reenviar; recomendar `Idempotency-Key` nas criações da API (decisão pendente) |
| I-05 | Lotes do SGC no início do mês excedem o limite | Definir o limite de requisições; o SGC distribui a carga e trata `429` |
| I-05 / I-06 | Credencial válida usada contra outro tenant | Vínculo interno do service principal com o tenant; resposta que não revela existência |
| I-07 | Carregar o SDK do provedor exige liberar a origem dele na política de segurança de conteúdo | Liberar somente as origens oficiais, **a validar** na documentação do PagBank |
| I-08 | Resposta perdida após criar a cobrança | Persistir a intenção antes da chamada; reconciliar por consulta com a referência interna |
| I-09 | Ambiente local sem endereço acessível pelo provedor | Homologar notificações em ambiente com endereço externo; a consulta de status com reconciliação cobre o ambiente local |
| I-09 | Notificação forjada informa outro tenant | O tenant é recuperado da associação interna com a cobrança criada, nunca do conteúdo da notificação |
| I-07 / I-08 | Débito com 3DS indisponível em sandbox ou recusado pelo emissor de teste | Registrar a limitação real e o impacto; não declarar o método homologado sem evidência |

## 4. O que cada organização usa

| Integração | Lume Digital | Vértice |
|---|---|---|
| I-01 a I-03 (pessoas) | Sim | Sim |
| I-04 a I-06 (sistema interno) | Não | Sim |
| I-07 (cartões e 3DS) | Não (Pix) | Sim |
| I-08 a I-10 (cobrança e confirmação) | Sim (Pix) | Sim (crédito; débito como alternativa) |
| I-11 (webhooks de saída, P1) | Não previsto | Desejado |
| I-12 (importação CSV, P1) | Desejado | Desejado |
| I-13 (SSO, P2) | Não | Desejado |

Referências: [SOLUTION_DESIGN.md](SOLUTION_DESIGN.md),
[`../architecture/ARCHITECTURE.md`](../architecture/ARCHITECTURE.md#4-superfícies-http),
[`../adr/README.md`](../adr/README.md), [`../product/PRD.md`](../product/PRD.md).
