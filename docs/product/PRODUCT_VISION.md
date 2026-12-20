# Product Vision — Nexus SaaS

> **Summary (EN):** Nexus SaaS is a B2B multi-tenant work-management platform for small teams.
> Each company runs in an isolated organization, manages members with role-based access, tracks
> projects and tasks, and upgrades from a free plan to a paid plan through an integrated checkout
> (Pix, debit, credit). This document states the vision, target segment, problems, value
> proposition, positioning, non-goals and product principles. Everything here is a product
> proposal built on assumptions; nothing has been validated with real customers.

Status: **proposta**. Derivada do briefing de iniciação do projeto e conciliada com o Nexus SaaS
Blueprint v3.1 em 2026-12-20 ([rastreabilidade](../BLUEPRINT_TRACEABILITY.md)). O que excede o
blueprint é extensão proposta, pendente de aprovação.

Documentos relacionados: [PRD](PRD.md) · [Personas](PERSONAS.md) · [Jornadas](USER_JOURNEYS.md) ·
[Hipóteses e métricas](HYPOTHESES_AND_METRICS.md) · [Backlog](PRODUCT_BACKLOG.md) ·
[Riscos](PRODUCT_RISKS.md) · [Arquitetura](../architecture/ARCHITECTURE.md)

## 1. Visão

Dar a pequenas equipes um único lugar para organizar pessoas, projetos e tarefas, com a garantia
de que os dados de uma empresa nunca são vistos por outra e com uma jornada de contratação que
não exige contato comercial.

Frase de visão: **cada empresa opera na mesma plataforma como se ela fosse só sua.**

## 2. Segmento-alvo

| Dimensão | Definição |
|---|---|
| Tipo de cliente | Empresas B2B de pequeno porte |
| Tamanho da equipe | De 5 a 50 pessoas (hipótese de segmentação) |
| Exemplos de referência | Agências digitais, consultorias, empresas de serviços recorrentes |
| Maturidade atual | Gestão em planilhas, mensageria e e-mail, sem ferramenta dedicada ou com ferramenta subutilizada |
| Comprador | Sócio, diretor ou gestor de operações (persona OWNER) |
| Usuário diário | Gestores de projeto e colaboradores (personas MANAGER e MEMBER) |

Organizações fictícias usadas como referência em todo o projeto (dados sintéticos, nenhum cliente
real):

| Organização | Perfil | Slug |
|---|---|---|
| Agência Lume Digital | Agência digital, cerca de 12 pessoas, vários projetos curtos por cliente | `lume-digital` |
| Vértice Serviços Empresariais | Empresa de serviços B2B, cerca de 30 pessoas, contratos longos e auditoria interna | `vertice-servicos` |

## 3. Problemas de negócio

| # | Problema | Consequência para o cliente |
|---|---|---|
| 1 | Gestão de projetos fragmentada em planilhas | Versões divergentes, retrabalho, ninguém sabe qual é a fonte de verdade |
| 2 | Dificuldade para organizar equipes | Responsabilidades implícitas, tarefas sem dono |
| 3 | Falta de controle de permissões | Qualquer pessoa edita ou vê tudo; dados sensíveis expostos internamente |
| 4 | Informações espalhadas entre ferramentas | Tempo perdido procurando status; decisões com dado desatualizado |
| 5 | Ausência de rastreabilidade | Impossível responder "quem mudou isto e quando" |
| 6 | Dificuldade para acompanhar consumo e capacidade | Surpresa ao atingir limites; sem base para decidir o upgrade |
| 7 | Necessidade de isolamento entre empresas | Receio de adotar SaaS compartilhado por risco de vazamento |
| 8 | Falta de jornada integrada de contratação | Upgrade depende de contato manual, boleto avulso ou troca de e-mails |

## 4. Proposta de valor

Permitir que empresas usem a mesma plataforma SaaS de forma independente, com isolamento de dados,
colaboração, controle de acesso, auditoria e contratação de planos.

| Pilar | O que o cliente recebe | Como o produto sustenta |
|---|---|---|
| Isolamento | Dados de uma organização inacessíveis a qualquer outra | Tenant validado por membership + Row-Level Security no banco ([ADR-002](../adr/ADR-002-shared-database-row-level-security.md)) |
| Colaboração | Projetos e tarefas com responsáveis e estados claros | Gestão de projetos, tarefas e atribuições com controle de concorrência |
| Controle de acesso | Cada pessoa vê e faz apenas o que seu papel permite | Cinco papéis, matriz centralizada, deny-by-default ([matriz](ACCESS_CONTROL_MATRIX.md)) |
| Rastreabilidade | Histórico de ações relevantes por organização | Trilha de auditoria append-only |
| Capacidade previsível | Limite e consumo visíveis a qualquer momento | Planos FREE e PRO com quota aplicada de forma atômica |
| Contratação sem atrito | Upgrade feito pelo próprio OWNER em poucos passos | Checkout com Pix, débito e crédito; PRO ativado somente após confirmação financeira |

## 5. Posicionamento

Para **pequenas equipes B2B** que **gerenciam projetos em planilhas e ferramentas dispersas**, o
Nexus SaaS é uma **plataforma de gestão de organizações, equipes, projetos e tarefas** que
**combina isolamento forte entre empresas, permissões por papel e contratação self-service**.

O que o Nexus SaaS escolhe não disputar: profundidade de funcionalidades de gestão de projetos
(Gantt, dependências, automações, time tracking). O diferencial declarado é a combinação de
**isolamento verificável, controle de acesso e auditoria** com uma jornada simples.

Não há análise competitiva realizada. Qualquer comparação com produtos de mercado é hipótese até
ser pesquisada.

## 6. Objetivos de produto

| Objetivo | Resultado esperado | Como será observado |
|---|---|---|
| Ativação rápida | Uma organização nova chega ao primeiro projeto sem ajuda | Tempo de onboarding e tempo até o primeiro projeto |
| Colaboração real | Mais de uma pessoa por organização usando tarefas | Taxa de aceite de convites, adoção de tarefas |
| Confiança no isolamento | Nenhum acesso cruzado possível, demonstrável por teste | Suíte adversarial de isolamento, auditoria |
| Monetização coerente | O limite do FREE leva ao PRO sem bloqueio operacional | Utilização de quota, conversão FREE → PRO, conversão de checkout |

Definições e fórmulas em [Hipóteses e métricas](HYPOTHESES_AND_METRICS.md). Nenhum valor medido
existe até o produto ser executado.

## 7. Non-goals e anti-goals

**Non-goals** (fora do escopo, por decisão):

- Gestão avançada de projetos: Gantt, dependências entre tarefas, sprints, time tracking.
- Chat, comentários em tempo real, notificações push ou e-mail transacional próprio no P0.
- Aplicativo móvel nativo (a interface web é responsiva).
- Cobrança recorrente com renovação automática no P0 (a contratação é por período, paga uma vez).
- Múltiplos provedores de pagamento simultâneos.
- Marketplace, API pública aberta a terceiros sem vínculo com um tenant.
- Emissão fiscal, nota fiscal, conciliação contábil.

**Anti-goals** (o produto falha se isto acontecer, mesmo que "funcione"):

- Qualquer leitura ou escrita de dados entre organizações.
- Plano PRO ativado sem evidência confiável de confirmação financeira.
- Cobrança duplicada por clique duplo, retry ou notificação repetida.
- Autorização decidida pelo frontend.
- Métricas, depoimentos ou resultados fictícios apresentados como reais.
- Dados de cartão, tokens ou segredos persistidos ou registrados em log.
- Exclusão automática de dados do cliente por expiração de plano.

## 8. Princípios de produto

1. **Isolamento antes de funcionalidade.** Nenhuma funcionalidade é entregue se enfraquecer a
   separação entre organizações.
2. **O backend decide.** A interface pode ocultar ações, mas a regra vale no servidor.
3. **Negar por padrão.** O que não está explicitamente permitido na matriz é negado.
4. **Dado real ou nenhum dado.** O dashboard mostra o que o backend retorna; estados vazios são
   exibidos como vazios.
5. **O dinheiro exige prova.** Retorno do navegador, QR Code exibido ou mensagem de sucesso não
   ativam plano; só a confirmação verificada junto ao provedor ativa.
6. **Nunca destruir dado do cliente por regra comercial.** Expiração restringe criação, não apaga.
7. **Simplicidade de escopo.** Uma funcionalidade só entra se contribuir para a proposta de valor
   e tiver critério de aceite verificável.
8. **Transparência de limites.** Limite, consumo e validade do plano sempre visíveis.

## 9. Escopo por prioridade

`P0`, `P1` e `P2` indicam exclusivamente prioridade de produto.

| Prioridade | Conteúdo | Critério de conclusão |
|---|---|---|
| P0 | Autenticação, organizações, isolamento, memberships, convites, RBAC, projetos, tarefas, planos e quotas, auditoria, frontend, checkout (Pix, débito, crédito) em sandbox, testes, observabilidade básica, CI/CD, homologação ponta a ponta | Duas organizações operando de forma independente, sem acesso cruzado, com jornadas completas e pagamentos homologados nos três meios |
| P1 | Cache Redis, Transactional Outbox, RabbitMQ, workers, importação CSV, webhooks de integração, feature flags, DLQ, replay, observabilidade ampliada | Iniciado somente após aprovação dos requisitos críticos do P0 |
| P2 | SSO por tenant, ABAC avançado, armazenamento S3, Terraform, Kubernetes | Mediante ADR, critério de aceite e experimento isolado |

Detalhamento em [PRD](PRD.md) e [Backlog](PRODUCT_BACKLOG.md).

## 10. Limites desta visão

- Segmento, dores e proposta de valor são **suposições** do briefing; não houve entrevistas,
  pesquisa ou uso por clientes reais.
- As duas organizações de referência são **fictícias** e existem para exercitar requisitos,
  permissões e jornadas.
- O projeto roda em ambiente de laboratório. Não há implantação em produção nem receita.
