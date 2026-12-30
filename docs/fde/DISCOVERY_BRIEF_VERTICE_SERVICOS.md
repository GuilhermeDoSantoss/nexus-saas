# Discovery Brief — Vértice Serviços Empresariais

> **Summary (EN):** Simulated discovery for a fictitious 30-person B2B back-office services
> company that runs a few long, contract-based projects on per-contract spreadsheets and a
> legacy internal system. Core needs: segregation of duties, a queryable audit trail, corporate
> card payment, and a machine-to-machine integration bound to its own tenant.

> **Nota de simulação:** a Vértice Serviços Empresariais, as pessoas, o sistema interno "SGC" e
> os números abaixo são **fictícios e sintéticos**. Este documento simula um discovery; não
> registra conversa com cliente real. Metas não são resultados medidos.

| Campo | Valor |
|---|---|
| Organização | Vértice Serviços Empresariais (fictícia) |
| Slug proposto | `vertice-servicos` |
| Porte | ~30 pessoas |
| Sponsor | Roberto — diretor-geral |
| Decisora de conformidade e pagamento | Sônia — controller financeira |
| Ponto focal operacional | Paulo — gerente de operações |
| Ponto focal técnico | Otávio — analista de sistemas |
| Status do discovery | Simulado; hipóteses pendentes de validação na seção 9 |

## 1. Contexto

A empresa presta serviços terceirizados de back-office (rotinas administrativas, gestão de
facilities e atendimento de fornecedores) para outras empresas, sob contratos de 6 a 24 meses.
Mantém de 6 a 9 contratos simultâneos; cada contrato é tratado como um projeto longo, com uma
equipe dedicada e um coordenador. Um sistema interno legado, o SGC (Sistema de Gestão de
Contratos), guarda contratos e ordens de serviço, mas não controla tarefas nem responsáveis.

## 2. Objetivos de negócio

1. Responder em minutos, e não em dias, a "quem alterou o quê e quando" em auditorias de contrato.
2. Garantir que cada pessoa acesse apenas os contratos em que atua.
3. Eliminar a redigitação de ordens de serviço do SGC em planilhas.
4. Manter controle financeiro formal: pagamento por cartão corporativo e histórico consultável.

## 3. Fluxo operacional atual (as-is)

```mermaid
flowchart TD
    A[Contrato assinado e cadastrado no SGC] --> B[Paulo cria pasta de rede e planilha do contrato]
    B --> C[Coordenador mantém lista de tarefas na planilha]
    A --> D[Ordens de serviço são emitidas no SGC]
    D --> E[Analistas redigitam as ordens na planilha do contrato]
    C --> F[Permissão é dada por pasta de rede: tudo ou nada]
    E --> F
    F --> G[Mudanças de responsável e status sem registro de autoria]
    G --> H[Fechamento mensal: Sônia pede evidências de aprovações]
    H --> I[Coordenadores reconstroem o histórico a partir de e-mails]
```

## 4. Dores

| # | Dor | Evidência relatada (simulada) | Consequência |
|---|---|---|---|
| D1 | Sem trilha de auditoria | Evidências de fechamento reconstruídas por e-mail | 2 a 3 dias por fechamento (estimativa do cliente fictício) |
| D2 | Permissão por pasta é grosseira | Analista de um contrato abre planilhas de outro | Quebra de confidencialidade entre contratantes |
| D3 | Redigitação SGC → planilha | Ordens de serviço divergentes entre os dois lugares | Erros e retrabalho |
| D4 | Edição simultânea da planilha | Alterações sobrescritas sem aviso | Perda de informação |
| D5 | Desligamentos | Acessos de ex-colaboradores removidos com atraso | Risco de acesso indevido |
| D6 | Papéis informais | Coordenadores alteram permissões por conta própria | Sem segregação de funções |

## 5. Restrições

- Política interna: toda despesa recorrente passa pela controller e é paga com cartão corporativo.
- Auditorias contratuais exigem evidência de autoria e data das alterações.
- O SGC não será substituído; precisa continuar como origem das ordens de serviço.
- Existe provedor de identidade corporativo; a diretoria prefere login único (SSO).
- Janela de mudança limitada: a operação não pode parar durante a migração.

## 6. Requisitos levantados

### 6.1 Funcionais

| ID | Requisito | Capacidade | Prioridade |
|---|---|---|---|
| VERT-FR-01 | Provisionar a organização com o diretor-geral como OWNER | ORG | P0 |
| VERT-FR-02 | Papéis segregados por função (administração, coordenação, execução, leitura) | ACC | P0 |
| VERT-FR-03 | Impedir escalada de privilégio e remoção do último OWNER | ACC | P0 |
| VERT-FR-04 | Trilha de auditoria consultável: quem, o quê, quando | AUD | P0 |
| VERT-FR-05 | Um projeto por contrato, com equipe atribuída | PRJ | P0 |
| VERT-FR-06 | Atualizações concorrentes não sobrescrevem o trabalho de outra pessoa | PRJ, TSK, API | P0 |
| VERT-FR-07 | SGC cria e consulta projetos e tarefas por API | API, IAM | P0 (consulta). Criação: não atendido no P0 (`GOV-34`; confirmado pelo responsável em `GOV-45`) |
| VERT-FR-08 | Credencial do SGC vale somente para o tenant da Vértice e para os escopos concedidos | IAM, ISO | P0 |
| VERT-FR-09 | Contratar o PRO com cartão corporativo (crédito); débito com 3DS como alternativa | PAY, ENT | P0 |
| VERT-FR-10 | Pagamento recusado preserva o plano vigente; histórico de pagamentos consultável | PAY | P0 |
| VERT-FR-11 | Notificação financeira repetida não gera segunda ativação | PAY | P0 |
| VERT-FR-12 | Desligamento: membership revogada perde acesso imediatamente | ACC | P0 |
| VERT-FR-13 | Pessoa vinculada a mais de uma organização alterna o contexto com segurança | ORG, WEB | P0 |
| VERT-FR-14 | Importar os contratos e tarefas existentes por CSV | IMP | P1 |
| VERT-FR-15 | Login pelo provedor de identidade corporativo | IAM | P2 |
| VERT-FR-16 | Papel financeiro que contrata o plano e consulta pagamentos sem ser OWNER | ACC, PAY | Não atendido — lacuna |
| VERT-FR-17 | Auditor com leitura da trilha de auditoria sem poderes administrativos | ACC, AUD | Não atendido — lacuna (avaliar em P2) |
| VERT-FR-18 | SGC é notificado quando o status de uma tarefa muda | WHK | P1 |
| VERT-FR-19 | Comprovante fiscal da contratação | PAY | Fora de escopo |

### 6.2 Não funcionais

| ID | Requisito | Capacidade | Prioridade |
|---|---|---|---|
| VERT-NFR-01 | Isolamento entre organizações demonstrável, inclusive contra manipulação de identificadores | ISO | P0 |
| VERT-NFR-02 | Registros de auditoria não podem ser alterados nem excluídos | AUD | P0 |
| VERT-NFR-03 | Dados preservados após reinício e recuperáveis por restore | OBS | P0 |
| VERT-NFR-04 | Dados completos de cartão e CVV não armazenados nem registrados | PAY | P0 |
| VERT-NFR-05 | Erros da API em formato padronizado e estável (Problem Details) | API | P0 |
| VERT-NFR-06 | Limites de requisição previsíveis para a integração | API | P0 |

## 7. Solução proposta (to-be)

```mermaid
flowchart TD
    A[Roberto cria a organização vertice-servicos] --> B[Roberto contrata o PRO com cartão corporativo, com Sônia presente]
    B --> C[Paulo, como ADMIN, convida coordenadores e analistas com papéis definidos]
    C --> D[Coordenador cria um projeto por contrato e atribui a equipe]
    D --> E[Coordenador registra as ordens de serviço como tarefas]
    E --> F[Analistas atualizam somente as tarefas atribuídas a eles]
    F --> G[Toda ação relevante gera registro de auditoria]
    G --> H[Fechamento mensal: Paulo consulta a auditoria para Sônia]
    F --> I[SGC consulta o status das tarefas pela API]
    C --> J[Desligamento: ADMIN revoga a membership, com efeito imediato]
```

O registro das ordens de serviço é manual porque a criação de tarefas pelo SGC não é atendida no P0
(`VERT-FR-07`): a API de integração é somente leitura (`GOV-34`).

### 7.1 Mapeamento de configuração

| Pessoa (fictícia) | Função na empresa | Papel no Nexus | Justificativa |
|---|---|---|---|
| Roberto | Diretor-geral | OWNER | Responde pela organização; único papel que contrata o plano |
| Sônia | Controller financeira | ADMIN | Precisa consultar a auditoria; **não** consegue contratar o plano (lacuna VERT-FR-16) |
| Paulo | Gerente de operações | ADMIN | Convites, membros e todos os projetos |
| Denise, Marcelo | Coordenadores de contrato | MANAGER | Criam e conduzem os contratos em que estão atribuídos |
| Analistas (≈ 20) | Execução | MEMBER | Atualizam as tarefas atribuídas a eles |
| Vera | Qualidade / auditoria interna | VIEWER | Leitura dos contratos atribuídos; sem acesso à auditoria (lacuna VERT-FR-17) |
| Otávio | Analista de sistemas | — (sem papel obrigatório) | Opera a integração; a credencial é do SGC, não dele |
| SGC | Sistema interno | Service principal M2M | Vinculado ao tenant `vertice-servicos`, com escopos mínimos |

Estrutura de projetos: **um projeto por contrato**, com nome `<contratante> — <objeto>`. Com 6 a
9 contratos simultâneos, o limite FREE (5 projetos ativos) é insuficiente desde o primeiro dia:
o PRO é contratado antes da migração.

Matriz de permissões de referência:
[`../product/ACCESS_CONTROL_MATRIX.md`](../product/ACCESS_CONTROL_MATRIX.md).

### 7.2 Diferenças em relação à Agência Lume Digital

| Tema | Lume Digital | Vértice |
|---|---|---|
| Motivo principal da adoção | Confidencialidade entre clientes e prazo | Auditoria e segregação de funções |
| Momento do upgrade | Depois de atingir o limite FREE | Antes de migrar |
| Meio de pagamento | Pix | Crédito corporativo; débito com 3DS como alternativa |
| Uso de VIEWER | Contato externo do cliente | Qualidade interna |
| Integração | Nenhuma | API M2M com o SGC |
| Risco dominante | Esquecer a recontratação mensal | Lacunas de papel financeiro e de auditor |

## 8. Critérios de sucesso

Todos os valores são **metas a medir**, não resultados obtidos.

| # | Critério | Meta | Como medir |
|---|---|---|---|
| S1 | Tempo para responder "quem alterou o quê e quando" | ≤ 15 minutos por solicitação | Simulação de fechamento com consulta à auditoria |
| S2 | Pessoas com acesso a contratos em que não atuam | 0 | Revisão de atribuições e caso UAT-VERT-05 |
| S3 | Ordens de serviço redigitadas manualmente | 0 para contratos integrados. **Não alcançável no P0**, em que o SGC não cria tarefas (`GOV-34`) | Comparação SGC × tarefas criadas pela API |
| S4 | Tempo entre desligamento e perda de acesso | Imediato após a revogação | Caso UAT-VERT-13 |
| S5 | Chamadas da integração rejeitadas indevidamente | 0 em homologação | Registros da integração durante a homologação |
| S6 | Contratação do PRO com cartão concluída e ativada | 1 tentativa aprovada em sandbox por método | Casos UAT-VERT-09 e UAT-VERT-10 |
| S7 | Contratos ativos migrados | 100% antes do go-live | Checklist de migração do onboarding |

## 9. Questões abertas

| # | Questão | Por que importa | Dono |
|---|---|---|---|
| Q1 | A organização aceita que o OWNER execute o checkout no lugar da controller? | Alternativa é dar OWNER à controller, com poderes além do necessário | Roberto e Sônia (fictícios) / responsável pelo produto |
| Q2 | A criação de projetos e tarefas pela API M2M aceitará `Idempotency-Key`? | Retentativas do SGC após timeout podem duplicar registros | Engenharia (API). **Sem efeito no P0:** a API de integração não cria nada (`GOV-34`). A questão volta se um dia a escrita for aprovada (só leitura no P0: `GOV-45`) |
| Q3 | Quais escopos a API M2M expõe e com que granularidade? | Define o privilégio mínimo da credencial do SGC | Engenharia (IAM). **Respondida em parte (2026-12-21):** `projects:read` e `tasks:read`, um por recurso e ação, pedidos explicitamente pelo client; nenhum scope de escrita. A criação de tarefas pelo SGC (`VERT-FR-07`) exigirá `tasks:write`, que só entra com a aprovação dessa necessidade e a rota de criação ([ADR-004](../adr/ADR-004-oidc-bff-and-resource-server.md)). **Decidido em 2026-12-26 (`GOV-34`):** nenhuma escrita, confirmado em 2026-12-30 (`GOV-45`) |
| Q4 | Qual é o limite de requisições da API de integração? | O SGC emite lotes de ordens no início do mês | Engenharia (API). **Respondida em 2026-12-26 (`SEC-02`):** por service principal, rajada de 300 e 50 req/s sustentados ([limitação de taxa](../security/RATE_LIMITING.md)) |
| Q5 | O débito com 3DS funciona em sandbox com o cartão de teste disponível? | Limitações de sandbox ou emissor podem impedir a homologação desse método | Engenharia (PAY). A documentação publica cartões de teste com e sem desafio; a prova depende do acesso ao sandbox (`EXT-03`) |
| Q6 | Uma pessoa pode ter papéis diferentes por contrato (MANAGER em um, MEMBER em outro)? | O papel é por organização; coordenadores que executam em outro contrato ficam com poder além do necessário | Responsável pelo produto |
| Q7 | A auditoria pode ser exportada para anexar ao fechamento? | Sônia precisa de evidência fora da ferramenta | Responsável pelo produto |

## 10. Referências

- Requisitos do produto: [`../product/PRD.md`](../product/PRD.md)
- Jornadas: [`../product/USER_JOURNEYS.md`](../product/USER_JOURNEYS.md)
- Desenho da integração: [SOLUTION_DESIGN.md](SOLUTION_DESIGN.md#3-vértice-serviços-empresariais)
- Rastreabilidade: [REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md)
- Casos de aceite: [UAT_PLAN.md](UAT_PLAN.md)
