# Rastreabilidade de requisitos de cliente

> **Summary (EN):** Traceability matrix from each simulated customer need to the product
> capability, the Nexus feature or tenant configuration that addresses it, its product priority
> and the UAT case that verifies it. Needs not met in P0 are listed with the proposed workaround.

> **Nota de simulação:** necessidades, organizações e pessoas são **fictícias**. A coluna de
> verificação aponta para casos de UAT **ainda não executados**.

## 1. Convenções

- Origem: identificadores dos discovery briefs
  ([Lume](DISCOVERY_BRIEF_LUME_DIGITAL.md#6-requisitos-levantados),
  [Vértice](DISCOVERY_BRIEF_VERTICE_SERVICOS.md#6-requisitos-levantados)).
- Capacidade: códigos descritos em [README.md](README.md#4-como-os-artefatos-se-ligam-aos-requisitos-do-produto).
- Prioridade: P0, P1 e P2 são prioridades de produto, conforme
  [`../product/PRD.md`](../product/PRD.md).
- Verificação: caso em [UAT_PLAN.md](UAT_PLAN.md) ou cenário em
  [HOMOLOGATION_PLAN.md](HOMOLOGATION_PLAN.md).

## 2. Agência Lume Digital

| Necessidade | Capacidade | Funcionalidade ou configuração no Nexus | Prioridade | Verificação |
|---|---|---|---|---|
| LUME-FR-01 Criar organização e começar grátis | ORG, ENT | Provisionamento atômico: organização + OWNER + plano FREE + consumo inicial | P0 | UAT-LUME-01 |
| LUME-FR-02 Convidar com papel definido | ACC | Convite por e-mail do destinatário, com papel, expiração e uso único | P0 | UAT-LUME-02 |
| LUME-FR-03 Freelancer vê só o atribuído | ACC, PRJ, ISO | Papel MEMBER + atribuição ao projeto; projetos não atribuídos respondem como inexistentes | P0 | UAT-LUME-03 |
| LUME-FR-04 Gerente cria projeto e atribui equipe | PRJ | Papel MANAGER; um projeto por job; atribuição de membros | P0 | UAT-LUME-04 |
| LUME-FR-05 Tarefas com responsável, status e autoria | TSK, AUD | Tarefas com responsável e estados `TODO`, `IN_PROGRESS`, `BLOCKED`, `DONE`, `CANCELED`; alterações relevantes auditadas | P0 | UAT-LUME-05 |
| LUME-FR-06 Revogar freelancer imediatamente | ACC | Revogação de membership pelo ADMIN; autorização consulta a membership ativa a cada operação | P0 | UAT-LUME-06 |
| LUME-FR-07 Entender consumo e bloqueio de quota | ENT, WEB | Tela de consumo e limites; erro de quota com explicação e link para planos | P0 | UAT-LUME-07 |
| LUME-FR-08 Contratar PRO via Pix | PAY, ENT | Checkout com QR Code e Pix Copia e Cola; ativação após confirmação verificada no servidor | P0 | UAT-LUME-08, UAT-LUME-09 |
| LUME-FR-09 Arquivar e liberar quota | PRJ, ENT | Arquivamento preserva histórico e reduz o consumo de projetos ativos | P0 | UAT-LUME-11 |
| LUME-FR-10 Painel com indicadores reais | WEB | Dashboard com projetos ativos, tarefas pendentes, atrasadas e concluídas, membros, quota, plano e atividades recentes, conforme o papel (`WEB-05`) | P0 | UAT-LUME-12 |
| LUME-FR-11 Contato do cliente em leitura | ACC, PRJ | Papel VIEWER atribuído a um projeto | P0 (com restrição — ver 4) | UAT-LUME-13 |
| LUME-FR-12 Prazo por tarefa e alerta | TSK | Prazo opcional por tarefa e contagem das atrasadas no painel (`GOV-13`, `WEB-05`); alerta não previsto | P0 (prazo); alerta não atendido — ver 4 | — (sem caso de UAT) |
| LUME-FR-13 Importar a planilha | IMP | Importação CSV com dry-run e relatório | P1 | — (fora do UAT do P0) |
| LUME-FR-14 Convite chega ao destinatário | ACC | Mecanismo de disponibilização do convite em demonstração, a documentar | P0 | UAT-LUME-02 |
| LUME-NFR-01 Isolamento de outras organizações | ISO | Isolamento em camadas: autorização por membership + Row-Level Security | P0 | UAT-LUME-14 |
| LUME-NFR-02 Uso em celular | WEB | Interface responsiva | P0 | UAT-LUME-12 |
| LUME-NFR-03 Autenticação única pelo navegador | IAM | Login pelo Keycloak; sessão por cookie protegido | P0 | UAT-LUME-01 |
| LUME-NFR-04 Sem cobrança duplicada | PAY | Idempotência persistida; recuperação da cobrança existente | P0 | UAT-LUME-10 |
| LUME-NFR-05 Erros compreensíveis | WEB, API | Mensagens de erro derivadas de Problem Details | P0 | UAT-LUME-07, UAT-LUME-09 |

## 3. Vértice Serviços Empresariais

| Necessidade | Capacidade | Funcionalidade ou configuração no Nexus | Prioridade | Verificação |
|---|---|---|---|---|
| VERT-FR-01 Provisionar com o diretor como OWNER | ORG | Provisionamento atômico iniciado por Roberto | P0 | UAT-VERT-01 |
| VERT-FR-02 Papéis segregados | ACC | ADMIN (operações, controller), MANAGER (coordenadores), MEMBER (analistas), VIEWER (qualidade) | P0 | UAT-VERT-02 |
| VERT-FR-03 Sem escalada e sem remover o último OWNER | ACC | Invariantes de membership; matriz deny-by-default | P0 | UAT-VERT-03 |
| VERT-FR-04 Auditoria consultável | AUD | Consulta paginada da trilha por OWNER e ADMIN | P0 | UAT-VERT-04 |
| VERT-FR-05 Um projeto por contrato com equipe | PRJ | Projeto por contrato; equipe atribuída pelo coordenador | P0 | UAT-VERT-05 |
| VERT-FR-06 Sem sobrescrita em edição concorrente | PRJ, TSK, API | `ETag` e `If-Match`; conflito responde `412` | P0 | UAT-VERT-06 |
| VERT-FR-07 SGC cria e consulta por API | API, IAM | API de integração `/api/v1` com Client Credentials, somente leitura | P0 (consulta); criação não atendida no P0 (`GOV-34`) — ver 4 | UAT-VERT-07 |
| VERT-FR-08 Credencial restrita ao tenant e aos escopos | IAM, ISO | Service principal vinculado ao tenant; validação de emissor, audiência e escopos | P0 | UAT-VERT-08 |
| VERT-FR-09 PRO com cartão corporativo | PAY, ENT | Checkout com crédito à vista; débito com autenticação 3DS | P0 | UAT-VERT-09, UAT-VERT-10 |
| VERT-FR-10 Recusa preserva plano; histórico | PAY | Estado de recusa sem efeito na assinatura; histórico de pagamentos | P0 | UAT-VERT-11 |
| VERT-FR-11 Notificação repetida não duplica | PAY | Processamento idempotente das notificações financeiras | P0 | UAT-VERT-12 |
| VERT-FR-12 Desligamento com efeito imediato | ACC | Revogação de membership | P0 | UAT-VERT-13 |
| VERT-FR-13 Alternar entre organizações | ORG, WEB | Seletor de organizações; contexto validado no servidor | P0 | UAT-VERT-14 |
| VERT-FR-14 Importar contratos e tarefas | IMP | Importação CSV | P1 | — |
| VERT-FR-15 Login corporativo | IAM | SSO por tenant | P2 | — |
| VERT-FR-16 Papel financeiro | ACC, PAY | Não existe | Não atendido | — |
| VERT-FR-17 Auditor somente leitura | ACC, AUD | Não existe | Não atendido (avaliar com ABAC, P2) | — |
| VERT-FR-18 Notificar o SGC em mudanças | WHK | Webhooks de integração assinados | P1 | — |
| VERT-FR-19 Comprovante fiscal | PAY | Fora de escopo | Não atendido | — |
| VERT-NFR-01 Isolamento demonstrável | ISO | Autorização por membership + Row-Level Security; recurso de outro tenant responde `404` | P0 | UAT-VERT-15 |
| VERT-NFR-02 Auditoria imutável | AUD | Trilha append-only | P0 | UAT-VERT-04, HML-22 |
| VERT-NFR-03 Persistência e recuperação | OBS | Backup e restore validados em ambiente isolado | P0 | HML-23, HML-24 |
| VERT-NFR-04 Sem armazenar dados de cartão | PAY | Cartão cifrado no navegador pelo mecanismo oficial do provedor (ADR-007, seção 9), a provar em sandbox | P0 | HML-15 (inspeção) |
| VERT-NFR-05 Erros padronizados | API | Problem Details (RFC 9457) | P0 | UAT-VERT-07, UAT-VERT-08 |
| VERT-NFR-06 Limites de requisição previsíveis | API | Limite documentado e resposta `429` | P0 (valor inicial definido no `SEC-02`: [limitação de taxa](../security/RATE_LIMITING.md)) | UAT-VERT-07 |

## 4. Necessidades não atendidas no P0

| Necessidade | Por que não é atendida | Risco para o cliente | Contorno proposto | Encaminhamento |
|---|---|---|---|---|
| VERT-FR-16 Papel financeiro | A matriz tem cinco papéis; somente o OWNER contrata e consulta pagamentos | Controller depende do diretor, ou recebe poderes excessivos | Checkout feito por Roberto com Sônia presente; não promover Sônia a OWNER | Feedback de produto: avaliar permissão de faturamento separada |
| VERT-FR-17 Auditor somente leitura | A consulta de auditoria é de OWNER e ADMIN; VIEWER não a acessa | Qualidade interna sem acesso direto às evidências | Consulta conduzida por Paulo (ADMIN) a pedido de Vera, com registro do pedido | Avaliar em ABAC (P2) |
| VERT-FR-15 Login corporativo | SSO por tenant é P2 | Segunda credencial; desligamento exige revogar também no Nexus | Contas no Keycloak do Nexus; revogação de membership no checklist de desligamento | P2, mediante ADR |
| VERT-FR-14 / LUME-FR-13 Importação | Importação CSV é P1 | Migração manual | Migrar somente projetos ativos e tarefas abertas; histórico permanece na planilha em leitura | P1 |
| VERT-FR-18 Notificação ao SGC | Webhooks de saída são P1 | Status no SGC com atraso | Consulta periódica pela API, respeitando o limite de requisições | P1 |
| VERT-FR-19 Comprovante fiscal | Emissão fiscal não faz parte do produto | Controller sem documento fiscal | Histórico de pagamentos como comprovante de contratação em ambiente de demonstração | Fora de escopo; registrar como limitação |
| VERT-FR-07 Criação de projetos e tarefas pelo SGC (a consulta é atendida) | A API de integração é somente leitura no P0 (`GOV-34`) | Ordens de serviço continuam digitadas no Nexus | Coordenador cria a tarefa com o número da ordem no título; o SGC consulta o estado | **Não atendido no P0 (`GOV-34`)**; confirmado pelo responsável em `GOV-45` |
| LUME-FR-12 Alerta de atraso (o prazo é atendido) | O prazo por tarefa não gera notificação nem lembrete (`GOV-13`) | Ninguém é avisado de um prazo vencido | Acompanhar as tarefas atrasadas no painel | Não previsto; feedback de produto |
| LUME-FR-11 Leitura pelo contato do cliente (restrição) | VIEWER enxerga o projeto atribuído inteiro | Tarefas internas visíveis ao cliente da agência | Usar VIEWER externo só em projetos sem conteúdo sensível, até decisão | Decisão de produto pendente |
| Papel por projeto (Vértice Q6) | O papel vale para a organização inteira | Coordenador que executa em outro contrato mantém poderes de MANAGER | Aceitar o papel mais alto; restringir pela atribuição ao projeto | Avaliar em ABAC (P2) |
| Renovação do PRO (Lume Q4) | Contratação por período, sem renovação automática | Retorno ao limite FREE com projetos acima da quota | Lembrete operacional de recontratação | Feedback de produto |

## 5. Leitura crítica

1. **O P0 atende ao núcleo das duas organizações**: isolamento, papéis, projetos, tarefas, quota
   e contratação. Nenhuma lacuna impede o piloto.
2. **As lacunas concentram-se na Vértice**: governança (papel financeiro, auditor, SSO) e a criação
   de tarefas pelo SGC. Um cliente com esse perfil adota com restrições documentadas; convém
   tratá-las no kick-off.
3. **O prazo por tarefa, a dor mais sentida pela agência, é atendido** (`GOV-13`). Falta o alerta de
   atraso, que não está previsto.
4. **A integração M2M é somente leitura no P0** (`GOV-34`), com escopos e limite de requisições
   definidos: o conector do SGC pode começar pela consulta. A criação de tarefas, e com ela a
   idempotência, fica fora do P0 por decisão do responsável (`GOV-45`).
