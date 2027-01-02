# Riscos de produto e de negócio — Nexus SaaS

> **Summary (EN):** Register of product and business risks with probability, impact, mitigation,
> owner and status. The most severe are cross-tenant data exposure, PRO activation without real
> payment confirmation, PagBank behaviour not yet proven in the sandbox, an aggressive schedule and
> the absence of any validation with real customers. Probability and impact are qualitative
> judgements, not measurements.

Status: **registro inicial.** Probabilidade e impacto são avaliações qualitativas (Baixa, Média,
Alta), não medições. Riscos técnicos detalhados e modelo de ameaças ficam em `docs/security/`; este
documento cobre o ângulo de produto e de negócio.

Relacionados: [PRD](PRD.md) · [Hipóteses e métricas](HYPOTHESES_AND_METRICS.md) ·
[Backlog](PRODUCT_BACKLOG.md) · [Regras de domínio](DOMAIN_RULES.md)

**Donos (papéis do projeto):** Produto (visão de Product Manager), Engenharia (Tech Lead),
Implantação (Forward Deployed Engineer), Responsável pelo projeto (decisor final).

**Estados:** Aberto · Mitigação planejada · Mitigado · Aceito · Encerrado.

## 1. Resumo por severidade

| Severidade | Riscos |
|---|---|
| Crítica | R-01, R-05, R-06, R-12, R-13, R-25 |
| Alta | R-02, R-03, R-04, R-14, R-16, R-17, R-21 |
| Média | R-07, R-08, R-09, R-15, R-18, R-22, R-23 |
| Baixa | R-10, R-11, R-19, R-20, R-24 |

Critério: crítica = impacto alto com probabilidade média/alta, ou impacto alto sobre isolamento ou
dinheiro mesmo com probabilidade baixa; alta = demais riscos de impacto alto; média = impacto
médio; baixa = impacto baixo no contexto de laboratório.

## 2. Riscos de produto

| ID | Risco | Prob. | Impacto | Mitigação | Dono | Status |
|---|---|---|---|---|---|---|
| R-01 | Requisitos divergem do Blueprint v3.1 | Baixa (era média) | Alto | Conciliação feita em 2026-12-20 ([rastreabilidade](../BLUEPRINT_TRACEABILITY.md)); as divergências `GOV-15` (estado da organização e da assinatura) e `GOV-16` (escopo dos papéis) foram **decididas em 2026-12-20**, e as extensões `GOV-04` e `GOV-05`, até 2026-12-27 | Responsável pelo projeto | Mitigado |
| R-02 | Proposta de valor e personas não validadas com clientes reais | Alta | Alto | Tratar como proto-personas; não alegar validação; planejar entrevistas antes de qualquer decisão comercial | Produto | Aceito (contexto de laboratório) |
| R-03 | Matriz de permissões não reflete a necessidade real (ex.: MANAGER vê só projetos atribuídos) | Média | Alto | Escopo dos papéis decidido (`GOV-16`, `GOV-25`, `GOV-05`); matriz centralizada no código (`ACC-01`) facilita ajuste; UAT com as duas organizações fictícias | Produto | Mitigação planejada: falta a UAT (`VAL-04`) |
| R-04 | Escopo do P0 muito amplo para as janelas indicativas (autenticação, isolamento, RBAC, projetos, quotas, auditoria, frontend completo e três meios de pagamento) | Alta | Alto | Qualidade tem prioridade sobre data; entregar por capacidade com critérios de aceite; replanejar datas em vez de reduzir testes; explicitar o que não coube | Responsável pelo projeto | Aberto |
| R-05 | Vazamento de dados entre organizações | Baixa | Alto | Isolamento em camadas (validação de membership + RLS forçada + roles segregadas); suíte adversarial em PostgreSQL real como gate ([garantia de isolamento](../architecture/ISOLATION_ASSURANCE.md)); [runbook de suspeita de vazamento](../operations/runbooks/tenant-context-leak-investigation.md) | Engenharia | Mitigado: as camadas, a suíte e o runbook existem; falta o aceite formal de `ISO-04` e `ISO-05` |
| R-06 | PRO ativado sem pagamento real confirmado, ou cobrança duplicada | Baixa | Alto | Ativação somente após consulta autenticada ao provedor; idempotência persistida; ativação transacional única; testes de duplicidade, concorrência e divergência de valor ([pagamentos](../architecture/PAYMENTS.md)) | Engenharia | Mitigado no código, com o provedor simulado e com o adaptador do Pix contra um servidor local; faltam as provas em sandbox (`EXT-03`) |
| R-07 | Limite de 5 projetos no FREE mal calibrado (generoso demais ou restritivo demais) | Média | Médio | Limite no catálogo, ajustável sem código; acompanhar utilização de quota quando houver uso | Produto | Aceito (valor de demonstração) |
| R-08 | Convites sem envio de e-mail geram atrito e baixa taxa de aceite | Média | Médio | Tornar explícito na interface que o link deve ser entregue por quem convida; reavaliar serviço de e-mail após o P0 | Produto | Aberto |
| R-09 | Contratação por período sem renovação automática causa expiração por esquecimento | Média | Médio | Exibir validade em destaque; expiração preserva dados; avaliar aviso prévio na interface | Produto | Aberto |
| R-10 | Mensagem de limite atingido frustra quem não é OWNER e não pode resolver | Média | Baixo | Mensagem indica quem pode contratar e a alternativa de arquivar | Produto | Mitigação planejada |
| R-11 | Dashboard com poucos dados parece "vazio" em organizações novas | Média | Baixo | Estados vazios com orientação do próximo passo; nunca preencher com números fictícios | Produto | Mitigado no `WEB-05`: uma organização sem trabalho mostra os primeiros passos, marcados pelos números do backend. Se eles encurtam o caminho até a primeira tarefa só o uso real dirá |

## 3. Riscos de pagamentos e financeiros

| ID | Risco | Prob. | Impacto | Mitigação | Dono | Status |
|---|---|---|---|---|---|---|
| R-12 | O PagBank se comporta de forma diferente do que a documentação oficial descreve, ou ela é ambígua (idempotência em `POST /orders`, autenticidade das notificações, débito com cartão cifrado e 3DS) | Média | Alto | Documentação conferida em 2026-12-20 e 2026-12-29, com fato, inferência e lacuna separados ([ADR-007](../adr/ADR-007-payment-integration-strategy.md)); as ambiguidades viram provas de sandbox antes de concluir cada meio; o contrato do provedor fica só no adapter | Engenharia | Aberto: faltam as provas em sandbox (`EXT-03`) |
| R-13 | Sandbox ou conta não permite homologar os três meios (em especial débito com 3DS) | Média | Alto | Verificar habilitação da conta logo no início; documentar a limitação real e seu impacto; adapter simulado para testes locais não substitui a homologação | Implantação | Aberto |
| R-14 | Estorno e chargeback só são detectados em parte no P0: a plataforma avisa quando o provedor anuncia que a cobrança foi cancelada, mas não reconhece uma devolução parcial nem uma disputa aberta, e alguém precisa vê-las no painel do provedor | Alta (se houver uso real) | Alto | Registro auditado por um operador, que interrompe o PRO na hora ([runbook](../operations/runbooks/payment-treatment.md), `PAY-06`); declarar que o sistema não está financeiramente pronto para produção | Produto | Aceito para laboratório; bloqueia produção |
| R-15 | Notificações do provedor não alcançam o ambiente local | Alta | Médio | Confirmação por consulta autenticada e reconciliação independem da notificação para todo pagamento cuja cobrança é conhecida. A criação que ficou sem resposta depende dela ou de um operador | Engenharia | Mitigado pela reconciliação (`PAY-06`) e pelo recebimento (`PAY-05`); a entrega real depende de uma URL pública (`EXT-04`) |
| R-16 | Interpretação equivocada do escopo de segurança de dados de cartão | Média | Alto | Usar o mecanismo oficial de proteção no browser; não persistir nem registrar dados de cartão; documentar o escopo; não alegar certificação PCI DSS | Engenharia | Mitigação planejada |
| R-17 | Preço fictício tratado como preço real, ou cobrança real executada por engano | Baixa | Alto | Somente sandbox; credenciais de produção inexistentes no projeto; nenhuma cobrança real sem autorização explícita; preço rotulado como fictício | Responsável pelo projeto | Mitigação planejada |
| R-25 | Débito com 3DS pode não caber na política de conteúdo decidida para o checkout (`GOV-20`): a documentação do provedor orienta não restringir domínios, porque o desafio executa scripts e abre quadros de endereços que variam conforme o emissor | Média | Alto | Não liberar fonte curinga; observar as origens em sandbox com a política em modo somente-relatório; se não forem enumeráveis, levar as alternativas ao responsável pelo projeto ([ADR-007](../adr/ADR-007-payment-integration-strategy.md), seção 11). Crédito e Pix não dependem do desafio | Engenharia | Aberto |

## 4. Riscos de negócio e de adoção

| ID | Risco | Prob. | Impacto | Mitigação | Dono | Status |
|---|---|---|---|---|---|---|
| R-18 | Projeções de MRR, ARR ou margem interpretadas como resultados | Média | Médio | Rotular todo número como hipotético; separar cenário de medição; nenhuma receita real é alegada | Produto | Mitigação planejada |
| R-19 | Dependência de um único provedor de pagamento | Média | Baixo (laboratório) | Porta `PaymentGateway` desacopla o domínio; Cielo documentada como alternativa arquitetural, sem implementação paralela | Engenharia | Aceito |
| R-20 | Diferenciação insuficiente frente a ferramentas de gestão de projetos estabelecidas | Média | Baixo (laboratório) / Alto (produto real) | Posicionar em isolamento, controle de acesso e auditoria; análise competitiva ainda não realizada | Produto | Aberto |
| R-21 | Simulações com organizações fictícias apresentadas como experiência com clientes reais | Baixa | Alto (credibilidade) | Rotular sempre como fictício e sintético em toda a documentação e demonstração | Implantação | Mitigação planejada |
| R-22 | Ambiente de referência com 4 GB de RAM limita a execução local e induz redução de testes | Alta | Médio | Profiles de execução com limites; suítes pesadas em CI; informar o que rodou localmente e remotamente; nunca reduzir testes em silêncio | Engenharia | Mitigado em parte: limites e CI em vigor; falta medir na máquina de referência (`FND-10`) |
| R-23 | Onboarding de um integrador depende de processo ainda indefinido (cadastro de service principal e scopes) | Baixa (era média) | Médio | Processo e scopes definidos: vínculo criado por um operador ([runbook](../operations/runbooks/service-principal-link.md)) e dois scopes de leitura ([API de integração](../architecture/INTEGRATION_API.md), `GOV-34`) | Implantação | Mitigado (`IAM-05`, `API-07`) |
| R-24 | Remoção de membro deixa tarefas sem responsável sem que ninguém perceba | Média | Baixo | Comportamento decidido (Q6 da [matriz](ACCESS_CONTROL_MATRIX.md), `GOV-05`): cada tarefa que fica sem responsável gera um evento de auditoria, e a tarefa aparece como "Sem responsável" na interface | Produto | Mitigado em parte: ninguém é avisado, e não há filtro para essas tarefas |

## 5. Riscos que bloqueiam "pronto para produção"

O projeto permanece em laboratório. Antes de qualquer uso real, no mínimo:

| Bloqueio | Risco relacionado |
|---|---|
| Extensões que o blueprint não define: preço e período (`GOV-04`), papéis e máquinas de estado (`GOV-05`) já decididos; resta o aceite das transições de pagamento, com o `PAY-01`. As divergências `GOV-15` e `GOV-16` foram decididas em 2026-12-20 e deixaram de bloquear | R-01, R-03 |
| Homologação dos três meios concluída em sandbox (o contrato já foi conferido na documentação) | R-12, R-13 |
| Detecção automática de estorno e chargeback | R-14 |
| Validação de personas, proposta de valor e preço com clientes reais | R-02, R-07, R-20 |
| Revisão do escopo de segurança de dados de cartão | R-16 |
| Definição de termos de uso, privacidade e tratamento de dados pessoais (LGPD) — **não abordado neste projeto** | — |

## 6. Manutenção do registro

- Revisar a cada capacidade concluída e a cada decisão pendente resolvida.
- Risco materializado vira item do backlog ou incidente com runbook.
- Mudança de status exige evidência (teste executado, decisão registrada, documento atualizado).
