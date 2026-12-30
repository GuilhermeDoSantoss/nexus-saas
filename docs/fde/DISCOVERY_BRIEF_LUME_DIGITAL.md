# Discovery Brief — Agência Lume Digital

> **Summary (EN):** Simulated discovery for a fictitious 12-person digital agency that runs many
> short client projects in parallel on a shared spreadsheet. Core needs: freelancers must only
> see what they are assigned to, access must be revoked immediately at the end of a job, and the
> owner must be able to upgrade from FREE to PRO via Pix without talking to support.

> **Nota de simulação:** a Agência Lume Digital, as pessoas, os clientes da agência e os números
> abaixo são **fictícios e sintéticos**. Este documento simula um discovery; não registra
> conversa com cliente real. Metas não são resultados medidos.

| Campo | Valor |
|---|---|
| Organização | Agência Lume Digital (fictícia) |
| Slug proposto | `lume-digital` |
| Porte | ~12 pessoas fixas + 4 a 6 freelancers rotativos |
| Sponsor | Marina — sócia-diretora |
| Ponto focal operacional | Caio — head de operações |
| Status do discovery | Simulado; hipóteses pendentes de validação na seção 9 |

## 1. Contexto

A agência atende pequenas e médias marcas com campanhas, sites institucionais e gestão de redes
sociais. Trabalha com 8 a 14 projetos ativos ao mesmo tempo, com duração típica de 2 a 6 semanas.
A equipe fixa é pequena; picos são absorvidos por freelancers contratados por job.

## 2. Objetivos de negócio

1. Parar de perder prazos de entrega por falta de visão consolidada.
2. Impedir que freelancers vejam clientes e projetos que não lhes dizem respeito.
3. Reduzir o tempo que os gerentes gastam consolidando status toda sexta-feira.
4. Começar sem custo e pagar apenas quando o volume justificar.

## 3. Fluxo operacional atual (as-is)

```mermaid
flowchart TD
    A[Cliente pede job por e-mail ou mensagem] --> B[Caio registra linha na planilha geral de projetos]
    B --> C[Gerente cria aba do projeto e lista tarefas]
    C --> D[Planilha inteira é compartilhada por link com equipe e freelancers]
    D --> E[Status é combinado por mensagens e atualizado quando alguém lembra]
    E --> F[Sexta-feira: gerentes consolidam status manualmente]
    F --> G[Cliente pergunta andamento e recebe resposta de memória]
    D --> H[Fim do job: link deveria ser revogado e costuma ser esquecido]
```

## 4. Dores

| # | Dor | Evidência relatada (simulada) | Consequência |
|---|---|---|---|
| D1 | O link dá acesso à planilha inteira | Freelancer viu orçamento e briefing de outro cliente | Risco de confidencialidade contratual |
| D2 | Acesso de freelancer não é revogado | Links ativos meses depois do fim do job | Exposição prolongada de dados |
| D3 | Versões divergentes | Cópias locais da planilha com status diferentes | Retrabalho e prazos perdidos |
| D4 | Sem histórico | Não se sabe quem mudou um status nem quando | Discussões sem base, sem responsabilização |
| D5 | Consolidação manual | Cerca de 3 horas semanais por gerente (estimativa do cliente fictício) | Custo de coordenação |
| D6 | Sem visão de carga | Ninguém sabe quantos projetos e tarefas estão abertos | Aceite de jobs acima da capacidade |

## 5. Restrições

- Sem equipe de TI: a configuração precisa ser feita pela própria Marina ou pelo Caio.
- Uso frequente pelo celular (gerentes em reunião com clientes).
- Orçamento sensível: adesão só acontece se começar gratuita.
- Freelancers usam e-mails pessoais; não há diretório corporativo.
- Pagamentos da agência são feitos por Pix pela sócia-diretora.

## 6. Requisitos levantados

### 6.1 Funcionais

| ID | Requisito | Capacidade | Prioridade |
|---|---|---|---|
| LUME-FR-01 | Criar a organização em autoatendimento e começar no plano FREE | ORG, ENT | P0 |
| LUME-FR-02 | Convidar equipe e freelancers por e-mail, já com o papel definido | ACC | P0 |
| LUME-FR-03 | Freelancer enxerga somente os projetos em que foi atribuído | ACC, PRJ, ISO | P0 |
| LUME-FR-04 | Gerentes criam projetos por cliente/campanha e atribuem membros | PRJ | P0 |
| LUME-FR-05 | Tarefas com responsável, status e registro de quem alterou | TSK, AUD | P0 |
| LUME-FR-06 | Revogar o acesso de um freelancer com efeito imediato | ACC | P0 |
| LUME-FR-07 | Ver o consumo da quota e entender por que um novo projeto foi bloqueado | ENT, WEB | P0 |
| LUME-FR-08 | Contratar o PRO via Pix, sem suporte, com ativação após confirmação | PAY, ENT | P0 |
| LUME-FR-09 | Arquivar projeto concluído, preservando histórico e liberando quota | PRJ, ENT | P0 |
| LUME-FR-10 | Painel com projetos ativos, tarefas pendentes e concluídas | WEB | P0 |
| LUME-FR-11 | Contato do cliente da agência acompanha o projeto em modo leitura | ACC, PRJ | P0 (com restrição) |
| LUME-FR-12 | Prazo de entrega por tarefa e alerta de atraso | TSK | P0 (prazo, `GOV-13`); alerta não previsto |
| LUME-FR-13 | Importar a planilha atual | IMP | P1 |
| LUME-FR-14 | Entrega do convite por e-mail ao destinatário | ACC | P0 (mecanismo de entrega em demonstração a documentar) |

### 6.2 Não funcionais

| ID | Requisito | Capacidade | Prioridade |
|---|---|---|---|
| LUME-NFR-01 | Dados da agência inacessíveis a qualquer outra organização | ISO | P0 |
| LUME-NFR-02 | Interface utilizável em celular | WEB | P0 |
| LUME-NFR-03 | Sem instalação; autenticação única pelo navegador | IAM | P0 |
| LUME-NFR-04 | Clique duplo ou recarga da página não gera cobrança duplicada | PAY | P0 |
| LUME-NFR-05 | Mensagens de erro compreensíveis para usuário não técnico | WEB, API | P0 |

## 7. Solução proposta (to-be)

```mermaid
flowchart TD
    A[Marina cria a organização lume-digital no plano FREE] --> B[Caio, como ADMIN, convida equipe e freelancers com papel definido]
    B --> C[Gerente cria um projeto por job e atribui apenas quem participa]
    C --> D[Tarefas com responsável e status atualizados na plataforma]
    D --> E[Painel mostra projetos ativos, tarefas e uso da quota]
    E --> F{Sexto projeto ativo?}
    F -- Não --> C
    F -- Sim --> G[Criação bloqueada com explicação e caminho para planos]
    G --> H[Marina contrata o PRO via Pix]
    H --> I[Confirmação verificada no servidor ativa o PRO]
    I --> C
    D --> J[Fim do job: gerente arquiva o projeto e ADMIN revoga o freelancer]
```

### 7.1 Mapeamento de configuração

| Pessoa (fictícia) | Função na agência | Papel no Nexus | Justificativa |
|---|---|---|---|
| Marina | Sócia-diretora | OWNER | Responde pela organização e pelo pagamento |
| Caio | Head de operações | ADMIN | Convites, membros e visão de todos os projetos |
| Bianca | Gerente de projetos | MANAGER | Cria e conduz os projetos em que está atribuída |
| Tiago | Líder de criação | MANAGER | Idem, para projetos de criação |
| Lara, Rafael e demais internos | Designer, desenvolvedor, redatores | MEMBER | Atualizam as tarefas atribuídas a eles |
| Ícaro e demais freelancers | Freelancers por job | MEMBER | Visibilidade restrita aos projetos atribuídos |
| Helena | Contato de um cliente da agência | VIEWER | Leitura do projeto em que foi atribuída |

Estrutura de projetos: **um projeto por job** (cliente + entrega), com nome no padrão
`<cliente> — <entrega>`. Não há hierarquia de clientes no P0; o agrupamento é por convenção de
nome.

Plano: inicia no FREE. Com 8 a 14 jobs simultâneos, o limite de 5 projetos ativos é atingido na
migração; o PRO passa a ser necessário já na primeira semana de uso real. O período de 30 dias
sem renovação automática exige recontratação mensal manual (ver questão aberta Q4).

Matriz de permissões de referência:
[`../product/ACCESS_CONTROL_MATRIX.md`](../product/ACCESS_CONTROL_MATRIX.md).

## 8. Critérios de sucesso

Todos os valores são **metas a medir**, não resultados obtidos.

| # | Critério | Meta | Como medir |
|---|---|---|---|
| S1 | Tempo entre criar a organização e criar o primeiro projeto | ≤ 30 minutos | Registros de auditoria (provisionamento → primeiro projeto) |
| S2 | Convites aceitos em até 2 dias úteis | ≥ 80% | Convites aceitos ÷ convites enviados |
| S3 | Freelancers com acesso a projetos não atribuídos | 0 | Caso UAT-LUME-03 e revisão de atribuições |
| S4 | Tempo entre fim do job e revogação do freelancer | ≤ 1 dia útil | Auditoria de revogação × arquivamento |
| S5 | Contratação do PRO via Pix concluída sem suporte | ≤ 10 minutos do clique à ativação | Caso UAT-LUME-08 |
| S6 | Tempo semanal de consolidação de status por gerente | Redução de 3 h para ≤ 30 min | Entrevista após 4 semanas de uso |
| S7 | Projetos ativos migrados da planilha | 100% em até 5 dias úteis | Checklist de migração do onboarding |

## 9. Questões abertas

| # | Questão | Por que importa | Dono |
|---|---|---|---|
| Q1 | O VIEWER externo (contato do cliente) pode ver **todas** as tarefas do projeto atribuído? | Tarefas internas podem conter custos e comentários sensíveis | Responsável pelo produto |
| Q2 | Prazo por tarefa entra no escopo? **Respondida em 2026-12-24 (`GOV-13`): sim**, opcional e sem notificação | É a dor nº 1 declarada. O alerta de atraso continua fora; o painel conta as tarefas atrasadas | Responsável pelo produto |
| Q3 | Como o convite chega ao freelancer no ambiente de demonstração? | Sem envio de e-mail real, o onboarding depende de repasse manual do link | Engenharia (ACC) |
| Q4 | Aceita-se recontratar o PRO manualmente a cada 30 dias? | Esquecimento devolve a organização ao limite FREE com 8+ projetos ativos | Responsável pelo produto |
| Q5 | O MANAGER enxerga projetos de outros gerentes em que não está atribuído? **Respondida em 2026-12-20 (`GOV-16`): não** | Define se Bianca e Tiago cobrem férias um do outro sem intervenção do ADMIN. Com a decisão, o substituto precisa ser atribuído ao projeto (por OWNER, ADMIN ou pelo gerente do projeto) | Responsável pelo produto |

## 10. Referências

- Requisitos do produto: [`../product/PRD.md`](../product/PRD.md)
- Jornadas: [`../product/USER_JOURNEYS.md`](../product/USER_JOURNEYS.md)
- Rastreabilidade: [REQUIREMENTS_TRACEABILITY.md](REQUIREMENTS_TRACEABILITY.md)
- Casos de aceite: [UAT_PLAN.md](UAT_PLAN.md)
