# Diretrizes de revisão e entrega

Revisão crítica como Tech Lead, revisão de produto, explicação das decisões, Definition of
Done e formato obrigatório de entrega de cada microtarefa.

## Quando consultar

Ao concluir qualquer implementação ou edição, antes de apresentar o resultado, e ao revisar o
trabalho de outra pessoa ou sessão.

## 1. Postura

A revisão existe para **encontrar problemas na própria solução**, não para confirmar que ela
parece correta. Revisão que só conclui "está bom" sem ter procurado falhas concretas não conta
como revisão.

Pré-requisitos, sempre com ferramenta real:

1. `git status` e `git diff` — saber exatamente o que mudou.
2. **Reler do disco** cada arquivo alterado, inteiro, depois da última edição.
3. **Buscar referências impactadas** (`git grep`, `rg`): chamadores, implementações, testes,
   documentação, configuração, OpenAPI, migrations.
4. Executar build e testes impactados e **ler** o resultado.

Sem esses quatro passos, nenhuma afirmação de "corrigido", "consistente" ou "passando" é
permitida.

## 2. Revisão de Tech Lead

### 2.1 Revisão obrigatória antes de cada commit (regra permanente)

Vale para todo commit, inclusive de documentação, e sobrevive a qualquer compactação de contexto
(`CLAUDE.md`, seção 3.2). A revisão é feita sobre o disco:

| Passo | O que fazer |
|---|---|
| 1 | Reler do disco cada arquivo modificado ou criado (nunca confiar no que a ferramenta de edição devolveu) |
| 2 | Revisar `git diff` e `git diff --staged`: só o escopo pedido, nenhuma remoção não pedida (`git diff --numstat`) |
| 3 | Conferir os requisitos e os critérios de aceite da microtarefa no checklist |
| 4 | Verificar camadas, fronteiras de módulo, SOLID, DDD e Clean Architecture |
| 5 | Procurar bugs, duplicação, código morto, complexidade desnecessária e comentários que deixaram de ser verdadeiros. Os comentários dos arquivos tocados estão em português brasileiro |
| 6 | Revisar segurança, isolamento multi-tenant, concorrência, ordem de locks, transações e performance |
| 7 | Procurar regressões e alterações acidentais em arquivos vizinhos |
| 8 | Executar os testes relevantes ao que mudou |
| 9 | Corrigir os achados e repetir a revisão sobre o resultado (segunda revisão) |

Só então o commit. **Antes do push:** gate completo sem cache e nova revisão do conjunto da
entrega. **No relatório:** tabela de achados com severidade (seção abaixo), descrição e correção
aplicada, inclusive "nenhum achado" quando for o caso.

### O que procurar

| Tema | Verificar |
|---|---|
| Regressões | Comportamento existente alterado sem intenção; testes anteriores ainda válidos |
| Arquitetura | Violação de camadas, módulo acessando tabela/adapter de outro, dependência circular |
| Responsabilidade | Responsabilidades misturadas, classe excessivamente grande, God Object, lógica em controller |
| Duplicação | Mesma regra em dois lugares; DTOs ou validações redundantes |
| Dependências | Biblioteca sem uso concreto, versão dinâmica, lockfile desatualizado |
| Concorrência | Condição de corrida, ordem de locks, lost update, check-then-act sem proteção |
| Idempotência | Retry, clique duplo, mensagem/notificação repetida, chave com payload diferente |
| Transações | Fronteira errada, chamada externa dentro de transação, persistência parcial em falha |
| RLS | Tabela sem policy, contexto não definido, query fora do `TenantTransactionRunner`, teste conectando como dono |
| Vazamento entre tenants | Resposta, erro, log, cache, cursor ou métrica expondo dado de outro tenant |
| Autenticação | Rota sem proteção, validação de JWT incompleta, sessão mal configurada, CSRF ausente |
| Autorização | Permissão fora da matriz central, IDOR/BOLA, checagem só no frontend |
| Escalada de privilégios | Alteração de role indevida, último OWNER, convite para role superior |
| Secrets e dados sensíveis | Credencial no diff, dado sensível em log/auditoria/erro/trace |
| Performance | N+1, falta de índice, paginação ausente, consulta sem limite, transação longa |
| Exceções | Exceção engolida, `catch` genérico, erro interno exposto ao cliente |
| Testes | Teste vazio, assertion irrelevante, mock escondendo o problema real, teste que não falharia se o código estivesse errado, inconsistência entre implementação e teste |
| Documentação | README, ADR, OpenAPI, checklist ou guideline divergentes do código |
| Comentários e Javadoc | Contrato público ou componente crítico sem Javadoc; comentário incorreto, desatualizado ou que contradiz o código; comentário em inglês, fora das exceções de `guidelines_java.md`, seção 8; diário de desenvolvimento; comentário redundante (`guidelines_java.md`, seção 8) |
| Diagramas | Diagrama divergente do código, ou capacidade planejada apresentada como implementada |
| Chamadas externas | Suíte normal atingindo provedor; ausência de timeout |
| Nomenclatura | Rótulo cronológico proibido (ver `guidelines_git.md`) |

### Severidades

| Severidade | Critério | Ação |
|---|---|---|
| `BLOCKER` | Vazamento entre tenants, falha de autenticação/autorização, perda ou corrupção de dados, cobrança indevida, secret exposto, build quebrado | Corrigir antes de qualquer entrega |
| `CRITICAL` | Invariante de negócio desprotegida, condição de corrida real, idempotência falha, teste crítico ausente ou falso-verde | Corrigir antes da aprovação |
| `HIGH` | Violação de arquitetura, tratamento de erro incorreto, risco relevante de performance, contrato divergente, comentário que contradiz o código em segurança, transação, lock, idempotência ou isolamento | Corrigir na entrega ou justificar com pendência datada |
| `MEDIUM` | Manutenibilidade, duplicação, cobertura de cenário secundário, documentação incompleta, Javadoc obrigatório ausente, comentário incorreto fora dos temas críticos | Corrigir ou registrar no checklist |
| `LOW` | Clareza, nomes, redação de comentários, pequenos ajustes | Corrigir quando barato; opcional registrar |

`BLOCKER` e `CRITICAL` são corrigidos **antes** de apresentar o resultado. Após a correção:
reler os arquivos, reexecutar os testes impactados e revisar de novo.

### Registro de finding

Cada finding informa:

- **Severidade**
- **Arquivo**
- **Localização** (classe/método/linha)
- **Problema**
- **Causa**
- **Impacto**
- **Correção**
- **Evidência de validação** (comando executado e resultado, ou "pendente" com motivo)

Finding corrigido permanece no relatório, marcado como resolvido com a evidência. "Nenhum
finding" só é aceitável acompanhado da lista do que foi efetivamente inspecionado.

## 3. Revisão de Product Manager

Responder por escrito, em toda entrega:

1. Qual problema foi resolvido?
2. Qual persona foi beneficiada?
3. Qual valor foi entregue?
4. Os critérios de aceite foram atendidos? (com a evidência de cada um)
5. A jornada está coerente?
6. As regras de negócio estão corretas?
7. A solução é compreensível para o usuário?
8. Existe complexidade desnecessária?
9. Quais métricas permitem avaliar o resultado?
10. Existem inconsistências entre o produto documentado e o implementado?
11. Quais hipóteses continuam sem validação?
12. Qual deverá ser a próxima prioridade?

Parecer: `ACCEPTED` · `ACCEPTED WITH RESTRICTIONS` (listar as restrições) · `REJECTED`
(listar o que falta).

A revisão de produto é interna. **Não é** homologação por cliente ou stakeholder real e não
deve ser apresentada como tal.

## 4. Explicação obrigatória das decisões

Ao finalizar cada microtarefa, registrar por escrito:

- o que foi desenvolvido e por quê;
- qual problema técnico e qual problema de negócio resolve;
- por que a arquitetura e a metodologia escolhidas são adequadas;
- quais Design Patterns foram usados (e qual problema concreto justificou cada um);
- quais alternativas foram consideradas e por que foram descartadas;
- quais trade-offs foram aceitos;
- quais riscos foram mitigados e quais permanecem;
- o que aconteceria se alguém alterasse uma parte crítica do código, e quais invariantes
  seriam comprometidas;
- como os testes protegem essas invariantes;
- como a implementação pode evoluir.

Onde cada coisa fica: resumo técnico necessário para preservar invariantes → comentário no
código; decisão arquitetural com alternativas e consequências → ADR; narrativa completa →
relatório de entrega.

## 5. Definition of Done

Uma microtarefa só está concluída quando os itens aplicáveis estão **demonstrados**:

- [ ] Requisitos compreendidos
- [ ] Critérios de aceite definidos
- [ ] Valor de produto identificado
- [ ] Arquitetura revisada
- [ ] Código implementado
- [ ] Arquivos reais relidos
- [ ] Referências impactadas verificadas
- [ ] Invariantes protegidas
- [ ] Segurança revisada
- [ ] Testes unitários executados
- [ ] Testes de integração executados
- [ ] Testes de regressão executados
- [ ] Runtime validado
- [ ] Contratos atualizados
- [ ] Code Review crítico concluído
- [ ] Problemas críticos corrigidos
- [ ] Revisão de produto concluída
- [ ] Código documentado (Javadoc e comentários conforme `guidelines_java.md`, seção 8)
- [ ] Documentação atualizada
- [ ] Diagramas impactados regenerados e inspecionados visualmente
- [ ] Checklist atualizado
- [ ] Informações de commit preparadas
- [ ] Evidências registradas
- [ ] Riscos residuais documentados

Item não aplicável: justificar por escrito. Item não executado: **permanece pendente** — nunca
marcado como feito.

## 6. Formato obrigatório de entrega

Toda microtarefa é entregue nesta ordem:

1. **Executive Summary** — resumo da entrega e situação atual.
2. **Product Thinking** — problema, persona, jornada e valor entregue.
3. **Implementação Técnica** — classes, arquivos, componentes, responsabilidades e contratos.
4. **Decisões Arquiteturais** — decisões, alternativas, Design Patterns, justificativas e
   trade-offs.
5. **Change Impact Analysis** — impactos e consequências caso partes críticas sejam
   modificadas.
6. **Test Report** — comandos executados; ambiente; commit ou estado do código testado; testes
   executados, aprovados, reprovados e ignorados; limitações.
7. **Tech Lead Code Review** — findings, riscos, correções e parecer.
8. **Product Manager Review** — validação do produto, critérios de aceite e parecer.
9. **FDE Perspective** — impactos para onboarding, integração, implantação, operação e adoção.
10. **GitHub Delivery** — branch utilizada ou sugerida; mensagem de commit em inglês;
    descrição detalhada do commit; arquivos alterados; motivo das alterações; testes
    executados e resultados reais; riscos e limitações; título e descrição sugeridos do PR;
    comandos Git aplicáveis.
11. **Project Status** — checklist atualizado, pendências, riscos e próxima microtarefa.

**Parecer final**: `GO` · `CONDITIONAL GO` · `NO-GO`.

- `GO` exige: nenhuma validação crítica pendente e nenhum bloqueante identificado.
- `CONDITIONAL GO`: entrega utilizável com condições explícitas e verificáveis.
- `NO-GO`: bloqueante aberto, critério de aceite crítico não atendido ou validação essencial
  não executada.

No Test Report, separar o que rodou localmente, o que rodou em CI/remoto e o que não rodou.

## 7. Checklist do revisor

- [ ] Li o diff completo e reli os arquivos do disco?
- [ ] Busquei as referências impactadas com comando real?
- [ ] Procurei ativamente por falhas de isolamento, autorização, concorrência e idempotência?
- [ ] Li os comentários alterados contra o código e confirmei que continuam verdadeiros?
- [ ] Cada finding tem severidade, local, causa, impacto, correção e evidência?
- [ ] `BLOCKER`/`CRITICAL` corrigidos e revalidados?
- [ ] As 12 perguntas de produto foram respondidas com parecer?
- [ ] DoD conferida item a item, com pendências explícitas?
- [ ] O parecer final é coerente com as pendências?
