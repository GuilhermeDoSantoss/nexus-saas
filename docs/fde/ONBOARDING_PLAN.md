# Plano de onboarding

> **Summary (EN):** Step-by-step onboarding for the two simulated organizations, from kick-off to
> go-live: identity setup, tenant provisioning, role assignment, assisted spreadsheet migration
> (CSV import is P1), first project, training and go-live checklist, with responsibilities,
> risks and exit criteria. Durations are planning targets, not measured results.

> **Nota de simulação:** organizações e pessoas são **fictícias**. Este plano não foi executado;
> durações e metas são estimativas de planejamento.

## 1. Princípios

1. **Migrar o que está vivo.** No P0 não há importação CSV: somente projetos ativos e tarefas
   abertas são recriados na plataforma. O histórico fica na planilha, em modo leitura.
2. **Papéis antes de dados.** Ninguém é convidado sem papel definido e aprovado.
3. **Data de corte explícita.** A partir dela, a planilha deixa de ser atualizada.
4. **Aceite antes do go-live.** Os casos de [UAT_PLAN.md](UAT_PLAN.md) precisam estar aprovados
   pelo responsável da organização.
5. **Nada de cobrança real.** A contratação do PRO ocorre em sandbox.

## 2. Pré-requisitos comuns

| Item | Responsável | Verificação |
|---|---|---|
| Ambiente de homologação do Nexus disponível e homologado | Engenharia | [HOMOLOGATION_PLAN.md](HOMOLOGATION_PLAN.md) com critérios de saída atendidos |
| Lista de pessoas com e-mail e papel proposto | Ponto focal do cliente | Planilha de papéis aprovada pelo OWNER |
| Contas das pessoas no Keycloak do Nexus, com e-mail verificado. Não há autocadastro: quem opera o ambiente as cria | Engenharia (IAM) | Login de cada pessoa. Sem e-mail verificado, o convite não é aceito (`GOV-30`) |
| Lista de projetos ativos com equipe e tarefas abertas | Gerentes / coordenadores | Inventário de migração preenchido |
| Forma de entrega dos convites definida | Engenharia (ACC) | Procedimento documentado para o ambiente de demonstração |
| Credenciais de sandbox do provedor de pagamento configuradas | Engenharia (PAY) | Smoke de checkout em sandbox |

## 3. Agência Lume Digital

Duração-alvo: **5 dias úteis** entre kick-off e go-live.

| # | Passo | O que acontece | Responsável | Saída |
|---|---|---|---|---|
| 1 | Kick-off | Confirmar objetivos, metas de sucesso, data de corte e questões abertas do discovery | Marina, Caio, FDE | Ata com metas e data de corte |
| 2 | Identidade | Marina e Caio entram com as contas criadas para eles no Keycloak do Nexus (seção 2) | Marina, Caio | Dois logins funcionando |
| 3 | Provisionamento | Marina cria a organização `lume-digital`; plano FREE atribuído automaticamente | Marina | Organização ativa, Marina como OWNER |
| 4 | Papéis | Caio é convidado como ADMIN; em seguida convida gerentes (MANAGER) e equipe (MEMBER) | Marina, Caio | Convites aceitos pelos internos |
| 5 | Piloto | Bianca cria o projeto de um job real, atribui a equipe e cadastra as tarefas abertas | Bianca | Primeiro projeto em uso |
| 6 | Migração assistida | Gerentes recriam os demais jobs ativos por ordem de prazo; ao chegar ao sexto, a criação é bloqueada pelo limite FREE | Bianca, Tiago | Cinco projetos ativos e bloqueio demonstrado |
| 7 | Upgrade | Marina contrata o PRO via Pix em sandbox; após a confirmação, os jobs restantes são criados | Marina | Plano PRO ativo; todos os jobs ativos migrados |
| 8 | Freelancers | Caio convida freelancers como MEMBER; gerentes os atribuem somente aos jobs em que atuam | Caio, gerentes | Freelancers com visibilidade restrita |
| 9 | Treinamento | 30 min para gerentes (projetos, atribuição, arquivamento); 20 min para equipe (tarefas, celular) | FDE, Caio | Lista de presença e dúvidas registradas |
| 10 | UAT | Execução dos casos `UAT-LUME-NN` | Caio, gerentes, Marina | Casos aprovados ou defeitos registrados |
| 11 | Go-live | Planilha passa a leitura; rotina de revogação de freelancer entra no fim de cada job | Marina, Caio | Checklist da seção 3.1 concluído |

### 3.1 Checklist de go-live — Lume

- [ ] Todos os jobs ativos existem como projetos, com equipe atribuída.
- [ ] Nenhum freelancer está atribuído a projeto em que não atua (revisão por Caio).
- [ ] Plano PRO ativo e data de fim de vigência anotada por Marina.
- [ ] Lembrete de recontratação agendado para antes do fim da vigência.
- [ ] Planilha antiga em modo leitura; link público revogado.
- [ ] Rotina "fim do job": arquivar o projeto e revogar o freelancer.
- [ ] Casos de UAT aprovados por Marina.

### 3.2 Riscos — Lume

| Risco | Mitigação |
|---|---|
| Sexto projeto bloqueado em meio à migração gera frustração | Antecipar no kick-off; tratar o bloqueio como passo planejado (passo 6) |
| Freelancer não recebe ou não aceita o convite | Procedimento de reenvio; convite com validade conhecida |
| Planilha continua sendo usada | Data de corte comunicada por Marina; link revogado no go-live |
| PRO expira sem recontratação | Lembrete operacional; registrar como feedback de produto |

### 3.3 Critérios de saída — Lume

Go-live autorizado quando: checklist 3.1 completo, nenhum defeito de severidade alta ou crítica
aberto nos casos de UAT, e Marina registra o aceite (aceite simulado).

## 4. Vértice Serviços Empresariais

Duração-alvo: **15 dias úteis** entre kick-off e go-live, em três frentes paralelas: operação,
conformidade e integração.

| # | Passo | O que acontece | Responsável | Saída |
|---|---|---|---|---|
| 1 | Kick-off | Confirmar objetivos e metas; decidir o contorno das lacunas VERT-FR-16 e VERT-FR-17; definir ordem de migração dos contratos | Roberto, Sônia, Paulo, Otávio, FDE | Ata com decisões registradas |
| 2 | Identidade | Contas no Keycloak do Nexus para Roberto, Sônia e Paulo (SSO corporativo é P2) | Otávio, FDE | Três logins funcionando |
| 3 | Provisionamento | Roberto cria a organização `vertice-servicos` | Roberto | Organização ativa no plano FREE |
| 4 | Contratação | Roberto contrata o PRO com cartão corporativo em sandbox, com Sônia presente | Roberto, Sônia | Plano PRO ativo; pagamento no histórico |
| 5 | Papéis | Paulo e Sônia convidados como ADMIN; Paulo convida coordenadores (MANAGER), analistas (MEMBER) e qualidade (VIEWER) conforme planilha de papéis aprovada | Roberto, Paulo | Memberships conforme a planilha de papéis |
| 6 | Credencial de integração | Registro do service principal do SGC, vinculado ao tenant, com escopos mínimos; segredo entregue por canal seguro a Otávio | Engenharia (IAM), Otávio | Credencial de homologação ativa |
| 7 | Contrato piloto | Denise cria o projeto do contrato piloto, atribui a equipe e cadastra as tarefas abertas | Denise | Primeiro contrato em uso |
| 8 | Conector do SGC | Otávio implementa a consulta de projetos e tarefas pela API em homologação, com tratamento de erro e retentativa. O SGC não cria tarefas no P0 (`GOV-34`) | Otávio, FDE | Casos UAT-VERT-07 e UAT-VERT-08 executáveis |
| 9 | Migração por contrato | Demais contratos migrados um a um, em ordem definida no kick-off; a planilha de cada contrato passa a leitura ao final | Coordenadores, Paulo | Contratos ativos migrados |
| 10 | Auditoria | Fechamento simulado: Paulo consulta a trilha para responder às perguntas de Sônia | Paulo, Sônia | Roteiro de consulta validado |
| 11 | Treinamento | Sessões por perfil: administração (45 min), coordenação (45 min), execução (20 min por contrato) | FDE, Paulo | Lista de presença e dúvidas registradas |
| 12 | UAT | Execução dos casos `UAT-VERT-NN` | Paulo, coordenadores, Otávio, Sônia | Casos aprovados ou defeitos registrados |
| 13 | Go-live | Corte das planilhas; rotina de desligamento atualizada; integração apontada para o ambiente definitivo de demonstração | Roberto, Paulo, Otávio | Checklist da seção 4.1 concluído |

### 4.1 Checklist de go-live — Vértice

- [ ] Plano PRO ativo antes da migração do sexto contrato.
- [ ] Planilha de papéis aprovada por Roberto e revisada por Sônia.
- [ ] Nenhum analista atribuído a contrato em que não atua.
- [ ] Ao menos dois OWNERs **ou** risco de OWNER único aceito formalmente por Roberto.
- [ ] Credencial do SGC com escopos mínimos; segredo fora de repositórios e de e-mails.
- [ ] Conector do SGC trata `400`, `401`, `403`, `404`, `429` e `5xx` conforme
      [SOLUTION_DESIGN.md](SOLUTION_DESIGN.md#34-tratamento-de-erros-no-conector).
- [ ] Roteiro de consulta de auditoria validado por Sônia.
- [ ] Checklist de desligamento inclui "revogar membership no Nexus".
- [ ] Contornos das lacunas VERT-FR-16 e VERT-FR-17 registrados e aceitos.
- [ ] Casos de UAT aprovados por Sônia e Paulo.

### 4.2 Riscos — Vértice

| Risco | Mitigação |
|---|---|
| Controller não aceita o contorno de pagamento | Decisão no kick-off (passo 1); sem decisão, o passo 4 não ocorre |
| Débito com 3DS indisponível em sandbox ou recusado pelo emissor de teste | Homologar crédito como método principal; registrar a limitação real encontrada |
| Coordenadores não registram as ordens de serviço, que o SGC não cria no P0 (`GOV-34`) | Combinar no kick-off quem registra cada ordem. Se um dia a escrita for aprovada (fora do P0: `GOV-45`), definir a idempotência antes de o conector criar tarefas, para uma retentativa não as duplicar |
| Operação afetada na migração | Migração contrato a contrato, começando pelo de menor criticidade |
| OWNER único indisponível | Segundo OWNER ou aceite formal do risco |

### 4.3 Critérios de saída — Vértice

Go-live autorizado quando: checklist 4.1 completo, nenhum defeito de severidade alta ou crítica
aberto, integração do SGC aprovada em UAT-VERT-07 e UAT-VERT-08, e Sônia e Roberto registram o
aceite (aceite simulado).

## 5. Abordagem de migração de planilhas no P0

| Item da planilha | Tratamento |
|---|---|
| Projeto ativo | Recriado manualmente como projeto |
| Tarefa aberta | Recriada manualmente, inclusive na Vértice: a API de integração só lê no P0 (`GOV-34`) |
| Responsável | Atribuído após o aceite do convite |
| Projeto concluído | **Não migrado**; permanece na planilha em leitura |
| Histórico de alterações | **Não migrado**; a trilha de auditoria começa no go-live |
| Dados sensíveis sem lugar no modelo (orçamentos, valores de contrato) | **Não migrados**; permanecem nos sistemas de origem |

Quando a importação CSV (P1) existir, o inventário de migração passa a ser o arquivo de entrada,
com execução em modo dry-run antes da carga.

## 6. Handoff após o go-live

| Tema | Entregue a | Conteúdo |
|---|---|---|
| Administração de acessos | ADMIN da organização | Como convidar, alterar papel, revogar e consultar auditoria |
| Plano e pagamentos | OWNER | Vigência, recontratação, histórico de pagamentos |
| Integração (Vértice) | Otávio | Contrato da API, escopos, limites, tratamento de erros, rotação do segredo |
| Suporte | Ponto focal do cliente | Canal de suporte, informações a enviar (horário, organização, `correlationId` do erro) |

Referências: [`../product/USER_JOURNEYS.md`](../product/USER_JOURNEYS.md),
[SOLUTION_DESIGN.md](SOLUTION_DESIGN.md), [UAT_PLAN.md](UAT_PLAN.md).
