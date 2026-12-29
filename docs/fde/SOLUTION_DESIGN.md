# Solution Design por organização

> **Summary (EN):** Per-organization solution design on top of Nexus SaaS: tenant configuration,
> role assignment, project structure, payment path, data migration and operational handoff. For
> the services company it also specifies the machine-to-machine integration of its fictitious
> internal system: tenant-bound service principal, scopes, endpoints, error handling and
> idempotency. Integration details are proposals pending the API design.

> **Nota de simulação:** organizações, pessoas e o sistema "SGC" são **fictícios**. O desenho usa
> apenas capacidades previstas para o produto; itens marcados como **proposta** dependem de
> decisões de engenharia ainda não tomadas. Nada aqui foi implantado.

## 1. Elementos comuns

| Tema | Desenho |
|---|---|
| Modelo de tenant | Uma organização = um tenant, identificado por UUID e por slug único |
| Isolamento | Autorização por membership ativa + Row-Level Security no PostgreSQL ([arquitetura](../architecture/ARCHITECTURE.md#5-contexto-de-tenant-e-transações)) |
| Acesso humano | Navegador → BFF (`/app/api/v1`) com sessão por cookie protegido; nenhum token acessível ao JavaScript |
| Acesso de sistemas | API de integração (`/api/v1`) com JWT Bearer obtido por Client Credentials |
| Papéis | OWNER, ADMIN, MANAGER, MEMBER, VIEWER — [`../product/ACCESS_CONTROL_MATRIX.md`](../product/ACCESS_CONTROL_MATRIX.md) |
| Tarefas | Estados propostos: `TODO`, `IN_PROGRESS`, `BLOCKED`, `DONE`, `CANCELED` |
| Planos | FREE (5 projetos ativos) e PRO (50); PRO por R$ 49,90 / 30 dias, valor fictício aprovado para homologação (`GOV-38`) |
| Erros | Problem Details (RFC 9457) com `code` e `correlationId` |

Decisões de arquitetura que sustentam o desenho: [`../adr/README.md`](../adr/README.md).

## 2. Agência Lume Digital

### 2.1 Configuração do tenant

| Item | Valor |
|---|---|
| Nome | Agência Lume Digital |
| Slug | `lume-digital` |
| Plano inicial | FREE |
| Plano-alvo | PRO, contratado ao atingir o limite |
| Meio de pagamento | Pix |
| Integrações | Nenhuma no P0 |

### 2.2 Atribuição de papéis

| Pessoa (fictícia) | E-mail sintético | Papel | Escopo efetivo |
|---|---|---|---|
| Marina | `marina@lume-digital.example.com` | OWNER | Tudo, incluindo plano e pagamentos |
| Caio | `caio@lume-digital.example.com` | ADMIN | Convites, membros não-owner, todos os projetos, auditoria |
| Bianca | `bianca@lume-digital.example.com` | MANAGER | Cria projetos; gerencia os projetos em que está atribuída |
| Tiago | `tiago@lume-digital.example.com` | MANAGER | Idem |
| Lara, Rafael e demais internos | `lara@…`, `rafael@…` | MEMBER | Projetos atribuídos; tarefas próprias |
| Ícaro e demais freelancers | `icaro.freela@lume-digital.example.com` | MEMBER | Somente os jobs em que foi atribuído |
| Helena (contato de cliente) | `helena.cliente@lume-digital.example.com` | VIEWER | Leitura do projeto atribuído |

Regras operacionais da organização:

1. Freelancer **nunca** recebe papel acima de MEMBER.
2. Freelancer é atribuído por job; ao fim do job, o projeto é arquivado e, se não houver outro
   job, a membership é revogada.
3. VIEWER externo só é usado em projetos sem tarefas sensíveis, até a decisão da questão Q1 do
   [discovery](DISCOVERY_BRIEF_LUME_DIGITAL.md#9-questões-abertas).

### 2.3 Estrutura de projetos e tarefas

| Convenção | Regra |
|---|---|
| Granularidade | Um projeto por job (cliente + entrega) |
| Nome | `<cliente> — <entrega>`, por exemplo "Cliente Aurora — Campanha de lançamento" |
| Equipe | Somente quem atua no job |
| Prazo | Sem campo próprio: registrado no início do título da tarefa (`[dd/mm] …`), até decisão de produto |
| Encerramento | Arquivar o projeto ao entregar; a quota é liberada |

### 2.4 Caminho de pagamento

```mermaid
sequenceDiagram
    actor M as Marina (OWNER)
    participant W as Navegador
    participant N as Nexus (BFF)
    participant P as Provedor (sandbox)
    M->>W: Contratar PRO via Pix
    W->>N: Criar cobrança (Idempotency-Key)
    N->>P: Criar cobrança Pix
    P-->>N: QR Code e código copia e cola
    N-->>W: Cobrança aguardando pagamento
    M->>P: Paga pelo aplicativo do banco (simulado em sandbox)
    P-->>N: Notificação financeira
    N->>P: Consulta autenticada da cobrança
    N->>N: Valida referência, valor, moeda e estado e ativa o PRO
    W->>N: Consulta de status
    N-->>W: PRO ativo
```

O retorno do navegador ou a exibição do QR Code não ativam o plano; somente a confirmação
verificada no servidor. Os nomes de endpoints, cabeçalhos e estados do provedor foram conferidos na
documentação oficial do PagBank ([ADR-007](../adr/ADR-007-payment-integration-strategy.md)) e ainda não
foram provados em sandbox.

Dados do pagador (decisão `GOV-19`): no Pix, o checkout pede apenas o CPF ou CNPJ do pagador,
que é repassado ao provedor e não fica guardado no Nexus.

### 2.5 Migração de dados

| Origem | Destino | Como |
|---|---|---|
| Linhas de jobs ativos na planilha geral | Projetos | Recriação manual pelos gerentes, por ordem de prazo |
| Abas de tarefas abertas | Tarefas | Recriação manual, com responsável |
| Jobs concluídos e histórico | — | Permanecem na planilha, em leitura |

Volume estimado (sintético): 8 a 14 projetos e 60 a 120 tarefas abertas — viável manualmente em
um a dois dias.

## 3. Vértice Serviços Empresariais

### 3.1 Configuração do tenant

| Item | Valor |
|---|---|
| Nome | Vértice Serviços Empresariais |
| Slug | `vertice-servicos` |
| Plano inicial | FREE (somente até a contratação) |
| Plano-alvo | PRO, contratado antes da migração |
| Meio de pagamento | Cartão de crédito corporativo; débito com 3DS como alternativa |
| Integrações | SGC (sistema interno fictício) via API de integração |

### 3.2 Atribuição de papéis

| Pessoa ou sistema (fictícios) | Identificação sintética | Papel | Escopo efetivo |
|---|---|---|---|
| Roberto | `roberto@vertice-servicos.example.com` | OWNER | Tudo; executa a contratação |
| Sônia | `sonia@vertice-servicos.example.com` | ADMIN | Auditoria, membros não-owner, todos os projetos |
| Paulo | `paulo@vertice-servicos.example.com` | ADMIN | Idem; administra o dia a dia |
| Denise, Marcelo | `denise@…`, `marcelo@…` | MANAGER | Contratos em que estão atribuídos |
| Analistas | `analista01@…` a `analista20@…` | MEMBER | Contratos atribuídos; tarefas próprias |
| Vera | `vera@vertice-servicos.example.com` | VIEWER | Leitura dos contratos atribuídos |
| SGC | Service principal `sgc-vertice` | — (escopos M2M: `projects:read`, `tasks:read`; escrita pendente de aprovação) | Somente o tenant `vertice-servicos` (vínculo do `IAM-05`, ainda não implementado) |

Regras operacionais da organização:

1. Alteração de papel é feita somente por Paulo (ADMIN) ou Roberto (OWNER), a partir da planilha
   de papéis aprovada. É um combinado da organização, não um bloqueio do sistema: pela decisão
   `GOV-16`, qualquer ADMIN altera papéis e remove membros não-owner, inclusive outro ADMIN
   (Sônia e Paulo podem atuar um sobre o outro; nenhum dos dois atua sobre Roberto nem concede
   OWNER). O controle é a auditoria, que registra cada alteração.
2. Recomenda-se um segundo OWNER para continuidade; a escolha é de Roberto (ver
   [onboarding](ONBOARDING_PLAN.md#41-checklist-de-go-live--vértice)).
3. Desligamento: revogar a membership no mesmo dia; item obrigatório do checklist de RH.

### 3.3 Integração do SGC pela API M2M

**Objetivo:** eliminar a redigitação de ordens de serviço, criando tarefas a partir do SGC e
devolvendo ao SGC o status das tarefas.

```mermaid
sequenceDiagram
    participant S as SGC (fictício)
    participant K as Keycloak
    participant A as Nexus API (/api/v1)
    S->>K: Client Credentials (client sgc-vertice)
    K-->>S: Access token (emissor, audiência, escopos, expiração)
    S->>A: GET /organizations/{tenantId}/projects
    A->>A: Valida assinatura, exp, iss, aud, escopos e vínculo do service principal com o tenant
    A-->>S: Página de projetos (cursor)
    S->>A: POST /organizations/{tenantId}/projects/{projectId}/tasks
    A-->>S: 201 + ETag
    S->>A: GET .../tasks (consulta periódica de status)
    A-->>S: Tarefas e versões
```

| Aspecto | Desenho | Situação |
|---|---|---|
| Identidade do sistema | Client confidencial `sgc-vertice` no Keycloak, fluxo Client Credentials | Previsto no produto |
| Vínculo com o tenant | Associação interna no Nexus entre o service principal e o tenant; um claim do token, sozinho, não autoriza | Previsto no produto; modelo de dados a definir |
| Escopos | `projects:read`, `tasks:read`, `tasks:write`; `projects:write` somente se a criação de contratos for automatizada | **Proposta** — nomes e granularidade a definir |
| Privilégio mínimo no piloto | Coordenadores criam os projetos; o SGC apenas lê projetos e cria/atualiza tarefas | Recomendação |
| Endpoints consumidos | `GET /api/v1/organizations/{tenantId}/projects`; `GET`, `POST` e `PATCH` em `/api/v1/organizations/{tenantId}/projects/{projectId}/tasks` | Conforme contratos previstos; confirmar no OpenAPI |
| Paginação | Cursor, com limite máximo definido pelo servidor | Previsto |
| Concorrência | `PATCH` com `If-Match`; `412` exige reler e reaplicar | Previsto |
| Correlação | O SGC registra o `correlationId` de cada erro | Previsto |
| Ator na auditoria | O service principal aparece como ator das ações da integração | Previsto |
| Segredo | Guardado no cofre do SGC; nunca em repositório, e-mail ou planilha; rotação periódica | Responsabilidade da Vértice |
| Limite de requisições | Por service principal: rajada de 300 e 50 req/s sustentados (valor inicial, `SEC-02`); o SGC trata `429` esperando os segundos de `Retry-After` | Definido; recalibração com o teste de carga (`VAL-02`) |

**Mapeamento de dados (proposta):**

| SGC | Nexus | Observação |
|---|---|---|
| Contrato | Projeto | Criado pelo coordenador; o SGC guarda o identificador do projeto |
| Ordem de serviço | Tarefa | Título iniciado por `OS-<número>` para permitir conferência |
| Responsável da ordem | Responsável da tarefa | Precisa ser membro autorizado do projeto; caso contrário a criação é rejeitada |
| Situação da ordem | Estado da tarefa | SGC lê o estado; não força transições inválidas |

**Idempotência (ponto em aberto):** a criação de tarefas pela API ainda não tem
`Idempotency-Key` definida. Enquanto a decisão não é tomada, o conector adota a regra: após
timeout ou falha de rede em um `POST`, **consultar** as tarefas do projeto pelo prefixo
`OS-<número>` antes de reenviar. Recomenda-se ao produto aceitar `Idempotency-Key` nas criações
da API de integração (questão Q2 do
[discovery](DISCOVERY_BRIEF_VERTICE_SERVICOS.md#9-questões-abertas)).

### 3.4 Tratamento de erros no conector

| Resposta | Significado | Ação do SGC |
|---|---|---|
| `400` / `422` | Requisição inválida ou regra de negócio violada | Não repetir; registrar `code`, `detail` e `correlationId`; corrigir o dado |
| `401` | Token ausente, expirado ou inválido | Obter novo token uma vez e repetir; persistindo, alertar |
| `403` | Escopo insuficiente | Não repetir; revisar os escopos da credencial |
| `404` | Recurso inexistente **ou** de outro tenant | Não repetir; conferir identificadores |
| `409` | Conflito (duplicidade ou idempotência) | Não repetir; consultar o estado atual |
| `412` | Versão desatualizada | Reler o recurso, reaplicar a alteração e repetir uma vez |
| `429` | Limite de requisições | Aguardar o intervalo indicado e repetir com backoff exponencial e jitter |
| `500` / `503` / falha de rede | Erro transitório | Repetir com backoff, no máximo 5 tentativas; em `POST`, consultar antes de reenviar |

O conector nunca registra o token nem o segredo em log.

### 3.5 Caminho de pagamento

| Tema | Desenho |
|---|---|
| Quem executa | Roberto (OWNER), com Sônia presente — contorno da lacuna VERT-FR-16 |
| Método principal | Cartão de crédito, à vista |
| Método alternativo | Débito, com autenticação 3DS |
| Dados de cartão | Capturados e protegidos pelo mecanismo oficial do provedor no navegador; número completo e CVV não trafegam nem são armazenados em claro pelo Nexus — o cartão é cifrado no navegador pelo SDK do PagBank (ADR-007, seção 9), a provar em sandbox |
| Dados do pagador | CPF ou CNPJ do pagador e nome do portador do cartão; no débito, também nome, e-mail, telefone celular e endereço de cobrança, exigidos pela autenticação 3DS. Pedidos só para o meio escolhido, repassados ao provedor e não guardados pelo Nexus (decisão `GOV-19`, [ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 10). Roberto precisa ter esses dados à mão na contratação |
| Evidência para a controller | Histórico de pagamentos, aberto por Roberto: só o OWNER o vê, e a auditoria que Sônia consulta não mostra pagamentos. Não há documento fiscal |
| Limitações | Disponibilidade de 3DS em sandbox e comportamento de emissores de teste **a verificar**; a limitação real será registrada |

O Nexus não possui e não alega certificação PCI DSS; o escopo de dados de cartão é documentado
pela engenharia de pagamentos.

### 3.6 Migração de dados

| Origem | Destino | Como |
|---|---|---|
| Contratos ativos (SGC e planilhas) | Projetos | Criados pelos coordenadores, um contrato por vez |
| Tarefas abertas nas planilhas | Tarefas | Recriação manual; ordens de serviço novas entram pelo SGC |
| Ordens de serviço em aberto no SGC | Tarefas | Carga inicial pelo próprio conector, em homologação e depois no ambiente definitivo |
| Histórico e contratos encerrados | — | Permanecem nas planilhas e no SGC |
| Valores financeiros de contrato | — | Não migrados; permanecem no SGC |

## 4. Handoff operacional

| Bloco | Lume Digital | Vértice |
|---|---|---|
| Dono operacional | Caio (ADMIN) | Paulo (ADMIN) |
| Dono do plano | Marina (OWNER) | Roberto (OWNER), com acompanhamento de Sônia |
| Dono técnico | — | Otávio (integração) |
| Rotinas recorrentes | Revogar freelancers; arquivar jobs; recontratar o PRO | Revogar desligados; consultar auditoria no fechamento; rotacionar o segredo do SGC |
| Sinais de atenção | Consumo próximo do limite; vigência do PRO a vencer | Erros `401`/`403`/`429` na integração; OWNER único |
| Ao pedir suporte | Organização, horário e `correlationId` do erro | Idem, mais o identificador da requisição do SGC |
| Documentos entregues | Guia de administração de acessos; guia de planos | Idem, mais contrato da API, tabela de erros e procedimento de rotação de segredo |

## 5. Decisões que este desenho assume

| # | Premissa | Se for diferente |
|---|---|---|
| 1 | MANAGER gerencia apenas projetos em que está atribuído — **decidido em 2026-12-20 (`GOV-16`)** | Deixou de ser premissa: a cobertura entre gerentes e coordenadores se faz atribuindo o substituto ao projeto |
| 2 | Papel é por organização, não por projeto | Com papel por projeto, a tabela 3.2 seria simplificada |
| 3 | Escopos M2M com granularidade por recurso e operação | Com escopo único, o privilégio mínimo do SGC não é possível |
| 4 | PRO sem renovação automática | Com renovação, a rotina de recontratação desaparece |
| 5 | Ator de auditoria pode ser um service principal | Sem isso, a integração não é rastreável para a controller |
