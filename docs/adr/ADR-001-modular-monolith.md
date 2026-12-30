# ADR-001 — Monólito modular em vez de microsserviços

- **Status:** Proposto
- **Data:** 2026-12-20
- **Capacidades afetadas:** todas
- **Prioridade:** P0

## Contexto

O Nexus SaaS precisa entregar operações que cruzam capacidades com consistência forte:
provisionar organização + membership + plano + consumo + auditoria de forma atômica; criar projeto
verificando quota e registrando auditoria na mesma unidade; confirmar pagamento e ativar
assinatura sem estado intermediário visível. A equipe é pequena, o ambiente de desenvolvimento
tem 4 GB de RAM e o produto ainda está validando seu modelo.

## Decisão

Construir **um monólito modular**: um artefato implantável, um banco PostgreSQL, módulos por
capacidade de negócio (`organizations`, `access`, `projects`, `entitlements`, `payments`,
`audit`, `integrations`, `shared`, `bootstrap`) com camadas `domain`/`application`/`adapter`.

Fronteiras garantidas por:

1. Regras ArchUnit (direção de dependências, ausência de ciclos, domínio puro, acesso entre
   módulos apenas por `application.usecase` e `application.dto`).
2. Propriedade exclusiva de tabelas por módulo.
3. Grafo de dependências acíclico documentado em
   [`ARCHITECTURE.md`](../architecture/ARCHITECTURE.md#32-dependências-permitidas-entre-módulos).

O worker assíncrono (P1) é o **mesmo artefato** executado com outro profile.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Microsserviços por capacidade | Escala e deploy independentes; isolamento de falhas | Transações distribuídas (sagas) para provisionamento, quota e ativação financeira; propagação de contexto de tenant entre serviços; custo operacional; inviável em 4 GB | Complexidade sem demanda: não há requisito de escala independente nem equipes separadas |
| Monólito em camadas técnicas (controller/service/repository globais) | Simples de iniciar | Regras espalhadas, acoplamento entre capacidades, impossível extrair um módulo depois | Viola coesão por capacidade e torna as fronteiras inverificáveis |
| Módulos como subprojetos Gradle separados | Fronteira verificada pelo compilador | Mais cerimônia de build; lentidão em máquina limitada | Adiado: ArchUnit entrega a mesma garantia com menos custo. Reavaliar se as regras forem violadas com frequência |

## Consequências

- Positivas: transações ACID locais para todas as invariantes críticas; um único contexto de
  tenant por transação; operação e depuração simples; ambiente local viável.
- Negativas: escala apenas horizontal do artefato inteiro; um defeito grave pode derrubar todas
  as capacidades; a disciplina de fronteiras depende dos testes arquiteturais, não do compilador.
- Caminho de evolução: um módulo com fronteira limpa e comunicação por outbox (P1) pode ser
  extraído no futuro. Isso exigiria um novo ADR e não é objetivo atual.

## Invariantes e impacto de mudança

- Se um módulo passar a consultar tabelas de outro, a propriedade dos dados se perde e a
  extração futura deixa de ser possível. Protegido por revisão e por testes ArchUnit sobre
  pacotes de persistência.
- Se o grafo ganhar um ciclo, a ordem de inicialização e de locks deixa de ser previsível.
  Protegido pela regra de ausência de ciclos.

## Itens não verificados

- ~~A capacidade de um único processo atender a meta de laboratório (50 req/s com p95 de leitura
  até 200 ms)~~: medida em laboratório em 2026-12-26 (`VAL-02`), com a meta atendida
  ([performance](../testing/PERFORMANCE.md)). O limite de saturação não foi medido.
