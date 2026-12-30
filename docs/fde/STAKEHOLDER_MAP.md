# Stakeholder Map

> **Summary (EN):** Stakeholders of the two simulated onboardings, with interest, influence,
> concerns, engagement approach and a RACI for onboarding activities. The agency has a single
> decision maker; the services company splits sponsorship, compliance and technical ownership.

> **Nota de simulação:** organizações, pessoas e cargos são **fictícios**. O mapa simula a
> análise de stakeholders de um onboarding; não descreve pessoas ou empresas reais.

## 1. Como ler

- **Interesse**: quanto o resultado afeta o trabalho da pessoa (Alto / Médio / Baixo).
- **Influência**: capacidade de aprovar, bloquear ou atrasar a adoção (Alta / Média / Baixa).
- **Estratégia**: gerir de perto (alto/alta), manter satisfeito (baixo interesse/alta
  influência), manter informado (alto interesse/baixa influência), monitorar (baixo/baixa).

## 2. Agência Lume Digital

| Stakeholder | Função | Papel no Nexus | Interesse | Influência | Preocupação principal | Abordagem de engajamento |
|---|---|---|---|---|---|---|
| Marina | Sócia-diretora, sponsor e pagadora | OWNER | Alto | Alta | Custo e confidencialidade entre clientes | Decisão em reuniões curtas; mostrar o bloqueio do limite FREE e o caminho de upgrade antes da migração |
| Caio | Head de operações | ADMIN | Alto | Alta | Esforço de migração e de administração de acessos | Parceiro diário do onboarding; treinar convites e revogação primeiro |
| Bianca | Gerente de projetos | MANAGER | Alto | Média | Perder tempo com mais uma ferramenta | Migrar um job real dela como piloto |
| Tiago | Líder de criação | MANAGER | Médio | Média | Rigidez do fluxo de tarefas | Apresentar a ele os estados de tarefa (`GOV-05`) e colher o que faltar |
| Lara, Rafael (equipe interna) | Execução | MEMBER | Médio | Baixa | Mais um lugar para atualizar status | Treinamento de 20 minutos; uso pelo celular |
| Ícaro (freelancers) | Execução por job | MEMBER | Baixo | Baixa | Atrito de acesso com e-mail pessoal | Convite com instruções mínimas; nenhuma configuração |
| Helena | Contato de cliente da agência | VIEWER | Médio | Média (indireta, via satisfação do cliente) | Ver andamento sem pedir | Só após decisão sobre a questão Q1 do discovery |

```mermaid
quadrantChart
    title Lume Digital — interesse x influência
    x-axis Baixo interesse --> Alto interesse
    y-axis Baixa influência --> Alta influência
    quadrant-1 Gerir de perto
    quadrant-2 Manter satisfeito
    quadrant-3 Monitorar
    quadrant-4 Manter informado
    Marina: [0.85, 0.95]
    Caio: [0.9, 0.8]
    Bianca: [0.8, 0.55]
    Tiago: [0.55, 0.5]
    Equipe interna: [0.55, 0.2]
    Freelancers: [0.2, 0.15]
    Helena: [0.5, 0.45]
```

**Leitura:** há um único centro de decisão (Marina) e um operador-chave (Caio). O risco de
adoção está nos gerentes: se Bianca e Tiago não migrarem os jobs, a planilha continua viva.

## 3. Vértice Serviços Empresariais

| Stakeholder | Função | Papel no Nexus | Interesse | Influência | Preocupação principal | Abordagem de engajamento |
|---|---|---|---|---|---|---|
| Roberto | Diretor-geral, sponsor | OWNER | Médio | Alta | Risco operacional na transição | Pontos de decisão formais; resumo executivo quinzenal |
| Sônia | Controller financeira | ADMIN | Alto | Alta | Rastreabilidade, segregação de funções, forma de pagamento | Demonstrar a auditoria com um fechamento simulado; tratar abertamente as lacunas VERT-FR-16 e VERT-FR-17 |
| Paulo | Gerente de operações | ADMIN | Alto | Alta | Continuidade dos contratos durante a migração | Planejar a migração contrato a contrato |
| Denise, Marcelo | Coordenadores de contrato | MANAGER | Alto | Média | Perder autonomia sobre permissões | Explicar o que MANAGER pode e não pode; envolver na definição de equipes |
| Analistas (≈ 20) | Execução | MEMBER | Médio | Baixa | Mudança de rotina | Treinamento por contrato, com tarefas reais |
| Vera | Qualidade / auditoria interna | VIEWER | Alto | Média | Acesso às evidências | Alinhar o contorno da lacuna VERT-FR-17 antes do go-live |
| Otávio | Analista de sistemas | — | Alto | Média (alta sobre a integração) | Estabilidade do contrato da API, segredo da credencial, retentativas | Sessão técnica dedicada; ambiente de homologação para o SGC |
| Segurança da informação (função acumulada por Otávio) | Aprovação técnica | — | Médio | Alta (veto) | Isolamento entre organizações e armazenamento de dados de cartão | Apresentar a estratégia de isolamento e o escopo de dados de cartão |

```mermaid
quadrantChart
    title Vértice — interesse x influência
    x-axis Baixo interesse --> Alto interesse
    y-axis Baixa influência --> Alta influência
    quadrant-1 Gerir de perto
    quadrant-2 Manter satisfeito
    quadrant-3 Monitorar
    quadrant-4 Manter informado
    Roberto: [0.5, 0.95]
    Sonia: [0.9, 0.85]
    Paulo: [0.85, 0.8]
    Coordenadores: [0.8, 0.55]
    Analistas: [0.5, 0.15]
    Vera: [0.8, 0.5]
    Otavio: [0.9, 0.6]
```

**Leitura:** o sponsor não é o usuário mais interessado. A decisão real depende de Sônia
(conformidade e pagamento) e de Otávio (viabilidade da integração). Duas lacunas do produto
atingem exatamente a stakeholder de maior influência; escondê-las compromete a adoção.

## 4. RACI do onboarding

R = responsável pela execução · A = aprova e responde pelo resultado · C = consultado ·
I = informado. "FDE" é o engenheiro de implantação do Nexus (papel simulado).

### 4.1 Lume Digital

| Atividade | Marina | Caio | Gerentes | Equipe / freelancers | FDE |
|---|---|---|---|---|---|
| Kick-off e definição de metas | A | R | C | I | R |
| Criação da organização | A/R | C | I | I | C |
| Definição de papéis e convites | A | R | C | I | C |
| Migração dos jobs ativos | I | A | R | C | C |
| Treinamento | I | A | R | R | R |
| Contratação do PRO via Pix | A/R | I | I | — | C |
| Execução do UAT | A | R | R | C | C |
| Decisão de go-live | A | R | C | I | C |

### 4.2 Vértice

| Atividade | Roberto | Sônia | Paulo | Coordenadores | Otávio | FDE |
|---|---|---|---|---|---|---|
| Kick-off e definição de metas | A | C | R | C | C | R |
| Criação da organização | A/R | I | C | I | I | C |
| Contratação do PRO com cartão | R | A | I | — | — | C |
| Definição de papéis e convites | I | C | A/R | C | I | C |
| Credencial e escopos da integração | I | C | C | — | A/R | R |
| Desenvolvimento do conector no SGC | I | — | C | — | A/R | C |
| Migração dos contratos ativos | I | I | A | R | C | C |
| Validação da trilha de auditoria | I | A | R | C | — | C |
| Execução do UAT | I | A | R | R | R | C |
| Decisão de go-live | A | C | R | C | C | C |

## 5. Riscos de stakeholder e mitigação

| Risco | Organização | Probabilidade | Impacto | Mitigação |
|---|---|---|---|---|
| Gerentes mantêm a planilha em paralelo | Lume | Alta | Alto | Data de corte acordada com Marina; migrar jobs ativos, não o histórico |
| OWNER esquece a recontratação do PRO | Lume | Média | Alto | Lembrete no calendário da Marina; registrar o risco como feedback de produto |
| Controller rejeita o contorno de pagamento pelo OWNER | Vértice | Média | Alto | Decidir Q1 do discovery no kick-off; registrar a decisão por escrito |
| Integração entrega menos do que o esperado: no P0 o SGC consulta, mas não cria tarefas (`GOV-34`) | Vértice | Média | Alto | Dizer isso no kick-off, antes de iniciar o conector. Escopos e limite de requisições já estão definidos (Q3 e Q4 do discovery); a escrita fica fora do P0 por decisão do responsável (`GOV-45`) |
| Coordenadores resistem à perda de controle de permissões | Vértice | Média | Médio | Mostrar que a atribuição de equipe ao projeto continua com eles |
