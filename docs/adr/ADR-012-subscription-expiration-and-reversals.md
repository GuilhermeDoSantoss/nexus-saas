# ADR-012 — Expiração de assinatura, estornos e chargebacks

- **Status:** Aceito para o P0 em 2026-12-25 (`GOV-14`); as pendências de pagamentos listadas em
  "Decisão de 2026-12-25" foram decididas em 2026-12-27 (`GOV-39`, emenda abaixo). A automação das
  reversões financeiras continua posterior ao P0
- **Data:** 2026-12-20
- **Capacidades afetadas:** Plans, Subscriptions & Quotas; Payment Processing; Project Management
- **Prioridade:** P0 (expiração) · posterior ao P0 (reversões financeiras)

## Contexto

O PRO é contratado por período, com pagamento único e sem renovação automática. Ao fim do
período a organização pode ter até 50 projetos ativos, acima do limite FREE de 5. É preciso
definir o que acontece sem destruir dados do cliente. Também é preciso definir o tratamento de
reversões financeiras antes de considerar o sistema pronto para produção.

## Decisão de 2026-12-25 (`GOV-14`)

Aprovado pelo responsável para o P0: PRO de 30 dias, sem renovação automática; vigência iniciada na
confirmação do pagamento; sem contratação antecipada enquanto houver PRO vigente; a expiração
preserva todos os projetos, que continuam editáveis e arquiváveis; novas criações respeitam a quota
vigente; reativar projeto arquivado fica fora do P0 (o item 4 abaixo não se aplica no P0); o período
contratado **continua correndo** durante a suspensão da organização.

Pendências registradas para o `PAY`, sem implementação agora: confirmação tardia (pagamento
confirmado depois do vencimento da cobrança ou do período), pagamentos simultâneos, sobreposição de
períodos, chargeback e reativação de assinatura suspensa. Recusar o checkout com PRO vigente **não**
elimina cobrança duplicada: dois checkouts abertos antes da primeira confirmação, ou uma confirmação
que chega atrasada, ainda podem gerar dois pagamentos confirmados; o `PAY` precisa de idempotência
por pagamento e de uma regra explícita para o segundo período.

## Emenda de 2026-12-25 (`ENT-04`, decisões D1 e D2)

- **D1:** o instante da vigência é a hora do PostgreSQL lida com `clock_timestamp()` numa instrução
  própria, logo depois de obtida a trava de quota, e não o `now()`, que é o início da transação e
  ficaria para trás numa espera por trava. O domínio recebe o instante de fora, o que mantém a
  lógica testável com instantes fixos (forma equivalente ao relógio injetável, aprovada). Provado
  por uma transação iniciada antes do fim do PRO que só obtém a trava depois dele e decide como FREE
  (`PlanValidityIntegrationTest`).
- **D2:** a rotina que audita o vencimento (item 5 abaixo) fica para os pagamentos (`PAY`).

**Como a D2 entrou (`PAY-06`, 2026-12-30).** Uma rotina da aplicação procura, a cada minuto, os períodos PRO que
acabaram e ainda não estão na auditoria, e grava `subscription.expired` com autor `SYSTEM`, visível para o OWNER e o
ADMIN. O que foi decidido ao construir:

- **O plano continua sem depender dela.** Ele muda no instante exato, por cálculo (item 1). A rotina parada atrasa uma
  linha do histórico e nada mais.
- **Uma vez só.** O período ganha a marca `expiration_recorded_at` na mesma transação do evento, no mesmo comando que
  encontra o período. Duas instâncias, ou uma queda no meio, não produzem dois eventos nem perdem um. A marca não é um
  status: `EXPIRED` continua a não existir.
- **"Encerrou" antes de "ativou".** Quem compra de novo antes de a rotina passar tem o fim do período anterior gravado na
  transação da compra, depois de a compra saber que não há PRO em vigor: o relógio é lido de novo, mais tarde, e o que
  tinha acabado para aquela resposta também acabou para o registro. Gravá-lo na transação da ativação não serviria: os
  eventos de uma transação têm o mesmo instante, e a ordem entre os dois na tela seria sorteada. A garantia vale para as
  compras feitas a partir desta entrega. Um período que acabou antes dela, com outra compra depois, entra na trilha na
  primeira rodada da rotina, com a data desse registro.
- **O instante do evento é o do registro** (o início da transação que o gravou), normalmente até um minuto depois do fim.
  Depois de uma parada da aplicação, a diferença é o tempo dela; o instante exato do fim é o do período, mostrado enquanto
  ele corre.
- **Um período interrompido não vence depois.** O fim dele já foi registrado, com `subscription.suspended`. E um período de
  uma organização suspensa vence como qualquer outro (`GOV-14`).

## Emenda de 2026-12-27 (`GOV-38` e `GOV-39`)

As pendências deixadas pela decisão de 2026-12-25 foram decididas pelo responsável. Conciliadas aqui
em 2026-12-29, antes do primeiro código de pagamento:

| Pendência | Decisão |
|---|---|
| Confirmação tardia | A confirmação financeira e a divergência são registradas sem perder histórico; nenhum período incompatível é ativado automaticamente; alerta e tratamento operacional |
| Pagamentos simultâneos e sobreposição de períodos | Um segundo pagamento não cria um segundo período; a divergência é registrada e encaminhada ao procedimento de devolução |
| Organização suspensa | O pagamento válido é confirmado e o período ativado; o bloqueio da organização continua |
| Estorno e chargeback | No P0, procedimento operacional auditado, sem movimentar dinheiro real. A tabela "Cancelamento, estorno e chargeback" descreve o comportamento-alvo da automação, posterior ao P0 |
| Retenção | Nenhum registro financeiro é excluído durante a homologação. A política definitiva precisa ser decidida antes de qualquer produção |

Como cada regra entra no desenho dos pagamentos: [ADR-007](ADR-007-payment-integration-strategy.md),
seção 12. Continua sem decisão se uma assinatura `SUSPENDED` pode voltar a `ACTIVE` e se um chargeback
deve bloquear nova contratação.

**Como o procedimento entrou (`PAY-06`, 2026-12-29).** Um operador registra a devolução ou a contestação de um pagamento
confirmado ([runbook](../operations/runbooks/payment-treatment.md)); o período que ele comprou, se ainda corre, passa a
`SUSPENDED` naquele instante. É o único caminho que grava esse status, e ele não tem volta: a role que o grava não
consegue gravar outro. As duas perguntas em aberto ficaram com a resposta mais conservadora para os dados e a menos
restritiva para o cliente: **uma assinatura interrompida não volta, e uma contestação não impede nova contratação.**
Mudar qualquer uma das duas exige decisão do responsável e uma migration.

## Decisão proposta

### Expiração do PRO

1. **O plano vigente é calculado, não agendado.** Plano efetivo = PRO se existir assinatura PRO
   com status `ACTIVE` e `starts_at <= agora < ends_at`; caso contrário, FREE. A verificação
   ocorre sob o lock de quota (ADR-006), com o instante lido depois de obtido o lock (emenda D1),
   portanto a expiração vale no instante exato, sem depender de job.
2. **Nenhum dado é excluído ou arquivado automaticamente.** Projetos e tarefas existentes
   continuam legíveis e editáveis. A organização preserva seus dados e volta às restrições do
   FREE.
3. **Criação de projeto bloqueada enquanto `active_projects >= 5`.** Arquivar projetos libera
   quota; quando o total fica abaixo do limite, a criação volta a funcionar. Contratar o PRO
   novamente também libera a criação.
4. Reativar um projeto arquivado conta como criação para fins de quota.
5. **Vencimento não é um status armazenado.** O Blueprint v3.1 define o status da assinatura
   como `ACTIVE`/`SUSPENDED`; não há `EXPIRED`. O vencimento deriva de `ends_at`. Uma rotina
   periódica apenas registra a auditoria do vencimento, para rastreabilidade e comunicação; a
   regra de acesso não depende dela.
6. A interface informa o estado "acima do limite do plano" e o caminho para regularizar
   (arquivar ou contratar novamente).

### Status armazenado da assinatura

| Status | Origem | Significado |
|---|---|---|
| `ACTIVE` | Blueprint | Assinatura válida; vale como PRO enquanto `starts_at <= agora < ends_at` |
| `SUSPENDED` | Blueprint (sem definir o gatilho) | **Decidido em 2026-12-20 (`GOV-15`):** benefício PRO bloqueado por decisão operacional ou financeira — estorno ou chargeback confirmado. Vale o limite FREE; nenhum dado é alterado. A suspensão da **organização** não é gatilho deste status |

O blueprint nomeia `SUSPENDED` mas não diz quando a assinatura entra nesse estado. O responsável
pelo projeto decidiu em 2026-12-20 (`GOV-15`) pela leitura acima. A alternativa descartada era
usar `SUSPENDED` como o estado gravado no vencimento do período, o que reintroduziria a
dependência de um job (ver "Invariantes"). Não existe status `EXPIRED`: o vencimento continua
derivado do período.

### Estado da organização e estado da assinatura são independentes

Decisão `GOV-15` (2026-12-20). São duas máquinas de estado, em aggregates e tabelas diferentes,
e nenhuma altera a outra:

- **Organização `SUSPENDED`** (`tenants.status`, módulo `organizations`): toda operação de
  negócio no contexto da organização é negada na resolução do contexto de tenant, com `403` e
  `code` específico; os dados são preservados. **A linha de `subscriptions` não muda.**
- **Assinatura `SUSPENDED`** (`subscriptions.status`, módulo `entitlements`): o benefício PRO
  fica bloqueado e vale o limite FREE. **A organização continua `ACTIVE`** e operando.
- **Assinatura vencida**: não é status; é o resultado de `agora >= ends_at` em uma assinatura
  `ACTIVE`.
- **Pagamento pendente ou recusado** (`payments.status`): preserva o plano vigente; nunca cria
  nem altera assinatura.

A comparação lado a lado — onde cada estado vive, gatilho, efeito no acesso, na quota e nos
dados, e como se sai dele — está em
[máquinas de estado](../architecture/data/state-machines.md#7-estados-que-não-se-confundem).

O período do PRO continua correndo enquanto a organização está suspensa (decidido em 2026-12-25,
`GOV-14`): ele é de calendário e **não é pausado**; qualquer compensação comercial fica fora do P0.

### Nova contratação

- Contratar com PRO vigente: **recusado no P0** — nenhuma cobrança é gerada enquanto houver
  período vigente. É a regra mais simples e a mais segura contra cobrança duplicada.
- Contratar com PRO expirado: o período começa na confirmação do pagamento.

Limitação de produto assumida: sem renovação automática e sem renovação antecipada, toda
organização PRO passa por um intervalo no limite FREE entre o vencimento e a nova contratação.
Para um cliente com mais de 5 projetos ativos, isso significa criação de projetos bloqueada
nesse intervalo. A primeira evolução recomendada após o P0 é a **renovação antecipada**
(contratar nos últimos dias do período, com o novo período iniciando ao fim do atual), que exige
representar um período futuro em `subscriptions`. Aviso de vencimento próximo na interface faz
parte do P0.

### Cancelamento, estorno e chargeback

| Evento | Comportamento definido | Implementação |
|---|---|---|
| Cancelamento de cobrança ainda não paga | Pagamento → `CANCELED`; nenhum efeito no plano | P0 |
| Cancelamento voluntário do PRO pelo cliente | Sem reembolso; o acesso vale até `ends_at` | P0 (apenas política documentada; não há ação de cancelar no produto) |
| Estorno após confirmação | Verificação por consulta autenticada → pagamento marcado como estornado → assinatura passa a `SUSPENDED` na data do estorno → auditoria. Dados preservados; vale a regra de "acima do limite" | **P0: registrado por um operador**, que confere no painel do provedor (`PAY-06`). **Aviso automático desde 2026-12-31:** quando o provedor anuncia a mudança e passa a mostrar a cobrança como cancelada, o alerta `NexusPaymentContradicted` chama alguém. Quem decide continua sendo uma pessoa |
| Chargeback / disputa | Mesmo tratamento do estorno, com registro distinto e alerta operacional | **P0: registrado por um operador**, com registro distinto (`PAY-06`). O mesmo aviso vale se a disputa cancelar a cobrança. A disputa em si não é detectada: o PagBank documenta notificações próprias dela (API de Chargeback), que não estão integradas |

O aviso depende de o provedor anunciar a mudança, e isso ainda não foi provado contra ele (`EXT-03`, `EXT-04`). Ele também
não alcança uma devolução **parcial**: a cobrança continua `PAID` no provedor (ADR-007). Enquanto a detecção não for
**completa**, uma contestação que ninguém viu no painel do provedor mantém o PRO ativo, e o sistema **não deve ser
considerado financeiramente pronto para produção**. Isso entra como risco residual explícito no checklist e no release.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Arquivar automaticamente os projetos excedentes | Volta ao limite sem ação do cliente | Decisão destrutiva tomada pelo sistema; qual projeto arquivar? | Proibido pelos requisitos |
| Bloquear toda a organização (somente leitura) | Forte incentivo à renovação | Punitivo; impede até a regularização por arquivamento | Hostil ao cliente |
| Período de carência após o vencimento | Experiência mais suave | Regra adicional sem evidência de necessidade | Candidata a experimento de produto |
| Expiração apenas por job agendado | Simples de entender | Janela entre o vencimento e a execução do job | A regra calculada elimina a janela |

## Consequências

- Positivas: comportamento determinístico e não destrutivo; nenhuma dependência de agendador
  para a regra de acesso.
- Negativas: uma organização pode operar indefinidamente com mais de 5 projetos, sem criar
  novos. É uma perda de receita potencial aceita em troca de não destruir dados.

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Basear o plano vigente em um campo de status atualizado por job | PRO continua valendo entre o vencimento e o job | Teste com relógio controlado: criação negada no instante seguinte a `ends_at` |
| Excluir ou arquivar dados na expiração | Perda de dados do cliente | Teste de expiração verificando contagem e estado dos projetos |
| Decrementar quota sem lock ao arquivar | Contador inconsistente | Verificação de consistência do contador (ADR-006) |

O uso de relógio injetável (`java.time.Clock`) nos use cases é requisito para esses testes.

## Itens não verificados

- Como o provedor notifica estornos e disputas (ADR-007, seção de itens não verificados:
  cancelamento, estorno e disputas).
- ~~Aprovação de produto das regras de nova contratação e de reativação de projeto arquivado~~:
  decididas em 2026-12-25 (`GOV-14`). Reativar projeto arquivado ficou fora do P0, então o item 4 da
  seção de expiração não se aplica nele.
- Representação do FREE e dos períodos em `subscriptions`: implementada no `ENT-01`, com o FREE como
  período base permanente; o checklist a mantém como extensão proposta, pendente de aprovação.
- Gatilho de `SUSPENDED` para a assinatura: o blueprint não o define; foi decidido em
  2026-12-20 (`GOV-15`) — estorno ou chargeback confirmado. No P0, só o registro de um operador o
  grava (`PAY-06`); o tratamento automatizado de reversões é posterior.
- Não decididos: se uma assinatura `SUSPENDED` pode voltar a `ACTIVE` (por exemplo, disputa
  revertida) ou se a única saída é uma nova contratação; se a nova contratação deve ser bloqueada
  depois de um chargeback. A implementação adota, até decisão em contrário, a resposta descrita em
  "Como o procedimento entrou".
