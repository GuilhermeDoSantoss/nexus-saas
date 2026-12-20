# Diretrizes de produto

Regras para requisitos, priorização, critérios de aceite, métricas e materiais de cliente.

## Quando consultar

Antes de definir ou alterar requisito, história, critério de aceite, prioridade, métrica,
documento em `docs/product/` ou `docs/fde/`, e ao fazer a revisão de produto de qualquer entrega.

## 1. Produto em uma frase

Plataforma B2B multi-tenant para pequenas equipes organizarem projetos, responsabilidades e
tarefas, com isolamento entre empresas, controle de acesso, auditoria e contratação de planos.

Problemas que o produto ataca: gestão fragmentada em planilhas, dificuldade de organizar
equipes, falta de controle de permissões, informação espalhada, ausência de rastreabilidade,
dificuldade de acompanhar consumo e capacidade, necessidade de isolamento entre empresas e
ausência de jornada integrada de contratação.

## 2. Personas

| Persona | Responsabilidade central |
|---|---|
| `OWNER` | Organização, membros, projetos, assinatura, pagamentos, configurações |
| `ADMIN` | Operação administrativa: convites, membros não-owner, projetos, auditoria |
| `MANAGER` | Criação e gestão de projetos e tarefas autorizados |
| `MEMBER` | Acompanha projetos atribuídos e atualiza as próprias tarefas |
| `VIEWER` | Leitura dos projetos autorizados |
| Integrador empresarial | Integra sistemas externos por APIs seguras e documentadas |

Toda funcionalidade nomeia a persona beneficiada. Funcionalidade sem persona não entra.

## 3. Regras de Product Thinking

1. Começar pelo **problema e pelo resultado esperado**, não pela solução.
2. Cada funcionalidade responde: qual dor resolve, para quem, e como saberemos que funcionou.
3. Decompor em microtarefas pequenas, testáveis e revisáveis, com dependências explícitas.
4. Preferir a menor solução que entrega o resultado; complexidade precisa de justificativa de
   valor ou de risco.
5. Funcionalidade que não contribui para a proposta de valor é questionada antes de ser
   construída — mesmo que esteja listada.
6. Regra de negócio ambígua não é decidida em silêncio no código: vira proposta explícita,
   registrada como decisão aberta no checklist até ser aprovada.
7. Divergência entre o produto documentado e o implementado é defeito, e é corrigida em um dos
   dois lados na mesma entrega.

## 4. Prioridades

`P0`, `P1` e `P2` são **exclusivamente** prioridades de produto. Não indicam ordem cronológica
nem servem de rótulo para branch, commit, PR, pacote ou seção de documento.

| Prioridade | Significado | Regra |
|---|---|---|
| `P0` | Essencial: sem isso não há produto demonstrável | Concluído quando duas organizações operam de forma independente, sem acesso cruzado, com jornadas completas e pagamentos homologados nos três meios |
| `P1` | Evolução operacional | Inicia após aprovação dos requisitos críticos do P0 |
| `P2` | Evolução empresarial | Só com ADR específico, critérios de aceite e experimento isolado |

Priorização dentro de uma prioridade: valor para a persona × risco reduzido × impacto, contra
esforço. Risco de segurança e de isolamento entre tenants sempre pesa como o mais alto.

## 5. Requisitos

- Identificadores estáveis: funcional `FR-<CAP>-NN`, não funcional `NFR-<TEMA>-NN`.
- Cada requisito: descrição, persona, prioridade, critérios de aceite, dependências e
  rastreabilidade para a microtarefa no checklist.
- Requisito não funcional é mensurável ou verificável (ex.: "recurso de outro tenant responde
  404" — não "o sistema é seguro").
- Limites e preços dos planos são **valores de demonstração**, definidos no backend e
  documentados como fictícios.

## 6. Critérios de aceite

Formato obrigatório Given/When/Then, verificável por teste automatizado ou roteiro de UAT:

```gherkin
Scenario: Free plan limit blocks a new project
  Given an organization on the FREE plan with 5 active projects
  When a MANAGER requests the creation of another project
  Then the request is rejected with a quota error
  And the number of active projects remains 5
  And the usage screen shows 5 of 5 projects
```

- Todo cenário positivo vem com os negativos relevantes (sem permissão, outro tenant, estado
  inválido, concorrência quando houver).
- Critério descreve comportamento observável, não implementação.
- Critério de aceite é **expectativa**. Só é marcado como atendido com evidência de execução.

## 7. Métricas

Toda métrica declarada traz um rótulo explícito:

| Rótulo | Significado |
|---|---|
| **Hipótese** | Valor esperado ou meta, ainda não medido |
| **Medido (laboratório)** | Medido em ambiente de teste com dados sintéticos; informar ambiente, data e commit |
| **Simulado** | Resultado de modelo ou cenário fictício (ex.: projeção financeira) |

- Nunca apresentar hipótese, meta ou simulação como resultado obtido.
- Métricas de produto acompanhadas: tempo de onboarding, sucesso na criação de organização,
  aceite de convites, tempo até o primeiro projeto, adoção de tarefas, utilização de quota,
  conversão FREE → PRO, conversão e abandono de checkout, aprovação de pagamentos, retenção.
- MRR, ARR, churn, receita e margem são **hipotéticos**: o modelo inicial é contratação por
  período, sem renovação automática. Projeção nunca é chamada de receita.
- Dashboard do produto mostra apenas dados reais do backend da organização.

## 8. Dados e clientes

- Somente **empresas fictícias** e **dados sintéticos**. Nomes, pessoas, e-mails e documentos
  são inventados e identificáveis como tal.
- Material de discovery, onboarding, UAT e estudo de caso deixa explícito que é **simulação**.
  Nunca apresentar como experiência com cliente real, depoimento real ou resultado real de
  negócio.
- Revisão de produto feita pela própria equipe/IA não é homologação por cliente ou
  stakeholder: dizer isso no parecer.
- Não alegar produção, certificação (ex.: PCI DSS) ou conformidade que não exista.

## 9. Perspectiva do cliente empresarial (FDE)

Cada entrega considera: como o cliente é integrado (onboarding), como migra do processo atual
(planilhas), como a entrega é homologada (UAT), como é operada e diagnosticada
(troubleshooting, runbooks) e o que facilita ou dificulta a adoção.

Requisito de cliente fictício é traduzido em: requisito do produto → configuração → permissão
→ jornada. Customização específica de um cliente que não generaliza é registrada como pedido,
não implementada por padrão.

## 10. Revisão de produto por entrega

Perguntas e pareceres (`ACCEPTED`, `ACCEPTED WITH RESTRICTIONS`, `REJECTED`) estão em
`guidelines_code_review.md`. A revisão de produto é obrigatória em toda entrega, inclusive as
puramente técnicas — nelas, o valor é habilitar ou proteger uma capacidade, e isso deve ser
dito.

## 11. Checklist rápido

- [ ] Problema, persona e valor identificados?
- [ ] Critérios de aceite em Given/When/Then, com cenários negativos?
- [ ] Prioridade P0/P1/P2 usada só como prioridade?
- [ ] Métricas rotuladas como hipótese, medido ou simulado?
- [ ] Dados sintéticos e empresas fictícias, sem aparência de cliente real?
- [ ] Decisão de negócio ambígua registrada como decisão aberta, não embutida no código?
- [ ] Documentação de produto coerente com o que foi implementado?
