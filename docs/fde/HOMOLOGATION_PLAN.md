# Plano de homologação

> **Summary (EN):** Homologation plan for the P0 core of Nexus SaaS using the two simulated
> organizations: environments, entry and exit criteria, 24 end-to-end scenarios plus negative
> and technical-failure scenarios, evidence to collect, defect severity policy and sign-off
> roles. Nothing has been executed; sign-off is simulated and is not real customer acceptance.

> **Nota de simulação:** organizações, pessoas e dados são **fictícios e sintéticos**. Nenhum
> cenário deste plano foi executado. A aprovação prevista aqui é **simulada**: representa a
> revisão interna do projeto e **não** equivale a aceite de cliente ou de stakeholder real.

## 1. Objetivo e escopo

Demonstrar, com evidências reproduzíveis, que duas organizações operam de maneira independente
na mesma plataforma, sem acesso cruzado, com jornadas completas e contratação do PRO nos três
meios de pagamento em sandbox.

| Dentro do escopo | Fora do escopo |
|---|---|
| Capacidades P0: IAM, ORG, ISO, ACC, PRJ, TSK, ENT, AUD, WEB, PAY, API | Capacidades P1 (cache, mensageria, importação CSV, webhooks de saída, feature flags), que terão homologação própria |
| Integração M2M do SGC fictício | Capacidades P2 (SSO, ABAC, armazenamento de arquivos, infraestrutura como código) |
| Backup, restore e reinício | Cobrança real e ambiente de produção |

## 2. Ambientes

| Ambiente | Composição | Uso | Observação |
|---|---|---|---|
| Local essencial | Aplicação, PostgreSQL, Keycloak, frontend | Verificação rápida de jornadas | Máquina de referência com 4 GB de RAM |
| Integração contínua | Todos os serviços necessários, Testcontainers, Playwright | Fonte de evidência das suítes automatizadas | Sem chamadas ao provedor de pagamento |
| Homologação de pagamentos | Ambiente com acesso ao sandbox do provedor e endereço de notificação acessível externamente | Cenários HML-13 a HML-20 | Execução explícita e separada das suítes normais |
| Recuperação | Instância isolada de PostgreSQL | Cenário HML-24 | Nunca sobre o banco em uso |

Cada execução registra o commit testado, a data, o ambiente e quem executou.

## 3. Critérios de entrada

- [ ] Gates de CI verdes no commit a homologar (build, testes unitários, integração, arquitetura,
      segurança, frontend).
- [ ] Testes adversariais de isolamento com PostgreSQL real aprovados.
- [ ] Realm de desenvolvimento do Keycloak reproduzível, com usuários sintéticos.
- [ ] Credenciais de sandbox do provedor configuradas fora do repositório
      ([passo a passo](../operations/PAGBANK_SANDBOX.md)).
- [ ] Limitações conhecidas do sandbox registradas (métodos, cartões de teste, 3DS). As publicadas pelo
      PagBank estão no [ADR-007](../adr/ADR-007-payment-integration-strategy.md), conferidas em 2026-12-29;
      faltam as que só o uso do sandbox revela.
- [ ] Dados sintéticos das duas organizações definidos, com as contas e o client criados no Keycloak e o
      client vinculado à organização B (seção 4).
- [ ] Nenhum defeito crítico ou alto conhecido em aberto.

## 4. Massa de dados sintética

| Organização | Usuários (domínio reservado `example.com`) | Papéis |
|---|---|---|
| A — Lume Digital (`lume-digital`) | `marina@lume-digital.example.com`, `caio@…`, `bianca@…`, `lara@…`, `icaro.freela@lume-digital.example.com`, `helena.cliente@lume-digital.example.com` | OWNER, ADMIN, MANAGER, MEMBER, MEMBER, VIEWER |
| B — Vértice (`vertice-servicos`) | `roberto@vertice-servicos.example.com`, `sonia@…`, `paulo@…`, `denise@…`, `analista01@…`, `vera@…` | OWNER, ADMIN, ADMIN, MANAGER, MEMBER, VIEWER |
| Ambas | `iris.consultora@example.com` | MEMBER em A e MEMBER em B |
| Integração | Service principal `sgc-vertice` | Vinculado somente a B |

O realm de desenvolvimento não traz estas contas nem o client `sgc-vertice`, e não permite
autocadastro. Quem opera o ambiente cria as contas no Keycloak, com o e-mail verificado (sem isso o
convite não é aceito, `GOV-30`), cria o client com os scopes `projects:read` e `tasks:read` e o vincula
a B pelo [runbook](../operations/runbooks/service-principal-link.md).

## 5. Cenários ponta a ponta

Status de todos os cenários: **Não executado**.

| ID | Cenário | Resultado esperado | Casos de UAT relacionados |
|---|---|---|---|
| HML-01 | Organização A é criada | Organização, OWNER, plano FREE, consumo inicial e auditoria criados atomicamente | UAT-LUME-01 |
| HML-02 | Organização B é criada | Idem; B não enxerga nenhum dado de A | UAT-VERT-01 |
| HML-03 | OWNER de A convida membro | Convite criado com papel, expiração e uso único; token não aparece em logs | UAT-LUME-02 |
| HML-04 | Membro aceita o convite | Membership criada no tenant correto; segundo uso do convite é rejeitado | UAT-LUME-02 |
| HML-05 | OWNER de B organiza a equipe | Papéis distribuídos; escalada de privilégio e remoção do último OWNER negadas | UAT-VERT-02, UAT-VERT-03 |
| HML-06 | Projetos criados em A e em B | Cada organização lista somente os próprios projetos | UAT-LUME-04, UAT-VERT-05 |
| HML-07 | Tarefas são atribuídas | Responsável precisa ser membro autorizado; transições inválidas rejeitadas | UAT-LUME-05 |
| HML-08 | Usuário com duas organizações alterna o contexto | Dados exibidos correspondem ao contexto selecionado e validado no servidor | UAT-VERT-14 |
| HML-09 | Usuário de A tenta acessar recurso de B | Tentativas por URL, identificador de projeto e identificador de tenant manipulados | UAT-LUME-14, UAT-VERT-15 |
| HML-10 | Acesso cruzado é negado | Resposta `404` sem revelar existência; nenhuma linha lida ou alterada | UAT-LUME-14, UAT-VERT-15 |
| HML-11 | Membership revogada perde o acesso | Próxima requisição do usuário revogado é negada, mesmo com sessão aberta | UAT-LUME-06, UAT-VERT-13 |
| HML-12 | Limite FREE é atingido | Sexto projeto ativo rejeitado por quota, com explicação e caminho para planos | UAT-LUME-07 |
| HML-13 | OWNER contrata o PRO via Pix | QR Code e Pix Copia e Cola exibidos; status acompanha a confirmação | UAT-LUME-08 |
| HML-14 | OWNER contrata o PRO via débito (cenário isolado) | Autenticação 3DS concluída; cobrança confirmada; nenhum dado completo de cartão em banco ou logs | UAT-VERT-10 |
| HML-15 | OWNER contrata o PRO via crédito (cenário isolado) | Cobrança à vista confirmada; nenhum dado completo de cartão em banco ou logs | UAT-VERT-09 |
| HML-16 | Pagamento confirmado ativa o PRO | Ativação somente após consulta autenticada ao provedor; assinatura, entitlements e auditoria gravados na mesma transação | UAT-LUME-08, UAT-VERT-09 |
| HML-17 | Pagamento pendente não ativa o PRO | Plano permanece FREE enquanto não houver confirmação | UAT-LUME-09 |
| HML-18 | Pagamento recusado preserva o plano vigente | Plano inalterado; usuário pode escolher outro método | UAT-VERT-11 |
| HML-19 | Notificação financeira duplicada não duplica a ativação | Uma única assinatura PRO e um único registro de ativação | UAT-VERT-12 |
| HML-20 | Quota PRO é disponibilizada | Limite de 50 projetos ativos em vigor; criação do sexto projeto passa a ser aceita | UAT-LUME-08 |
| HML-21 | Atualizações concorrentes respeitam o ETag | Segunda gravação com versão desatualizada recebe `412` | UAT-VERT-06 |
| HML-22 | Auditoria confirma as ações | Eventos das mudanças feitas de HML-01 a HML-21 presentes, com ator, ação, recurso e horário, exceto os de pagamento, que a consulta não mostra a nenhum papel: a evidência deles é o histórico de pagamentos, aberto pelo OWNER, e a ativação do PRO aparece na trilha; sem tokens ou dados de cartão; alteração direta dos registros negada | UAT-VERT-04 |
| HML-23 | Reinício da aplicação preserva os dados | Organizações, projetos, tarefas, assinaturas e auditoria intactos após reinício | — (técnico) |
| HML-24 | Restore recupera os dados em ambiente isolado | Contagens e amostras conferem; isolamento entre A e B continua efetivo após o restore; tempo e ponto de recuperação medidos | — (técnico) |

## 6. Cenários negativos e de falha técnica

| ID | Cenário | Resultado esperado |
|---|---|---|
| HML-NEG-01 | Requisição sem autenticação ao BFF e à API de integração | `401` |
| HML-NEG-02 | Mutação no BFF sem token CSRF | Rejeitada |
| HML-NEG-03 | Token da integração expirado, com emissor ou audiência incorretos, ou sem escopo | `401` ou `403`, conforme o caso |
| HML-NEG-04 | Service principal do SGC tenta operar no tenant A | Negado, sem revelar existência |
| HML-NEG-05 | Convite expirado, revogado ou aceito duas vezes em paralelo | Rejeitado; no máximo uma membership criada |
| HML-NEG-06 | Usuário sem papel OWNER tenta iniciar a contratação | `403` |
| HML-NEG-07 | Clique duplo e reenvio da mesma requisição de pagamento | Uma única cobrança; mesma resposta |
| HML-NEG-08 | Mesma chave de idempotência com conteúdo diferente | `409` |
| HML-NEG-09 | Timeout ou falha de comunicação com o provedor | Cobrança fica em estado a reconciliar; nenhuma nova cobrança é criada antes da consulta |
| HML-NEG-10 | Notificação financeira não autêntica | Rejeitada; plano inalterado |
| HML-NEG-11 | Notificação fora de ordem (confirmação antes de estado intermediário) | Estado final consistente |
| HML-NEG-12 | Valor ou moeda divergentes entre cobrança interna e provedor | PRO não é ativado; divergência registrada |
| HML-NEG-13 | Pix expirado | Cobrança marcada como expirada; nova cobrança pode ser gerada |
| HML-NEG-14 | Recarregar ou fechar a página durante o Pix | Cobrança existente é recuperada, sem gerar outra |
| HML-NEG-15 | Vinte criações simultâneas de projeto com cinco vagas de quota | Exatamente cinco criadas e quinze rejeitadas. Coberto por teste automatizado em PostgreSQL real (`ProjectQuotaConcurrencyIntegrationTest`); a execução na homologação continua pendente |
| HML-NEG-16 | Organização suspensa | Toda operação de negócio na organização, leitura ou mutação, pelo BFF e pela API de integração, recebe `403` com código específico; os dados ficam preservados; a organização continua na lista da identidade, com o estado `SUSPENDED`; a assinatura não muda (decisão `GOV-15`). Para suspender no teste, um operador da plataforma segue o [runbook](../operations/runbooks/organization-suspension.md) (`GOV-21`) |

A simulação de respostas do provedor nos cenários HML-NEG-09 a HML-NEG-13 segue os recursos de sandbox
descritos na documentação oficial do PagBank. No Pix, o simulador escolhe o resultado pelo **valor** da
cobrança, e não há simulação publicada de expiração nem de pagamento tardio. O que o sandbox não
permitir simular é coberto por testes automatizados com respostas controladas e registrado como limitação.

## 7. Evidências a coletar

| Evidência | Cenários | Formato |
|---|---|---|
| Relatórios das suítes automatizadas com commit identificado | Todos | Relatórios de teste publicados pelo CI |
| Capturas de tela e traces do Playwright | Jornadas de navegador | Imagens e traces |
| Requisições e respostas HTTP (sem cookies, tokens ou dados de cartão) | Negativos e integração | Arquivos de texto redigidos |
| Consultas ao banco comprovando ausência de linhas cruzadas | HML-09, HML-10, HML-24 | Saída de consulta com a role de runtime |
| Registros de auditoria correspondentes | HML-22 | Resposta da consulta de auditoria salva em arquivo (o produto não tem exportação) |
| Identificadores das cobranças de sandbox e seus estados | HML-13 a HML-20 | Tabela com identificador interno, método e estado |
| Inspeção de banco e logs em busca de dados de cartão | HML-14, HML-15 | Resultado da busca |
| Tempos de backup, restore e validação | HML-23, HML-24 | Registro cronometrado |

As evidências ficam em `evidence/`, organizadas por capacidade e data. Evidência sem commit
identificado não é aceita.

## 8. Política de severidade de defeitos

| Severidade | Definição | Exemplo | Efeito na homologação |
|---|---|---|---|
| Crítica | Vazamento entre organizações, ativação de plano sem confirmação financeira, perda de dados | Usuário de A lê projeto de B | Reprova; correção e reexecução completa dos cenários de isolamento ou de pagamento |
| Alta | Jornada essencial bloqueada ou regra de negócio violada | Sexto projeto criado no FREE | Reprova o cenário; correção obrigatória antes da saída |
| Média | Jornada concluída com contorno | Mensagem de erro incorreta, mas operação íntegra | Aprova com restrição registrada |
| Baixa | Cosmético | Alinhamento de tela | Não bloqueia |

## 9. Critérios de saída

- [ ] Os 24 cenários ponta a ponta executados, com evidências.
- [ ] Cenários negativos executados ou cobertos por teste automatizado referenciado.
- [ ] Zero defeitos críticos ou altos em aberto.
- [ ] Os três meios de pagamento homologados em sandbox **ou** limitação real do sandbox, da
      conta ou do emissor documentada com impacto.
- [ ] Restore validado em ambiente isolado, com tempo e ponto de recuperação medidos.
- [ ] Restrições e riscos residuais registrados.

## 10. Papéis de aprovação (simulados)

| Papel | Quem | Responsabilidade |
|---|---|---|
| Responsável pelo projeto | Autor do projeto | Decide GO, CONDITIONAL GO ou NO-GO |
| Revisão técnica | Tech Lead (papel exercido no projeto) | Confirma evidências, isolamento e riscos residuais |
| Revisão de produto | Product Manager (papel exercido no projeto) | Confirma critérios de aceite e coerência das jornadas |
| Representantes das organizações | Marina (Lume) e Sônia/Roberto (Vértice) — **fictícios** | Aceite simulado dos casos de UAT |

O parecer é registrado com data, commit e lista de restrições. **Aceite simulado não é
homologação por cliente real.**

Referências: [UAT_PLAN.md](UAT_PLAN.md), [REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md),
[`../architecture/ARCHITECTURE.md`](../architecture/ARCHITECTURE.md),
[`../adr/README.md`](../adr/README.md).
