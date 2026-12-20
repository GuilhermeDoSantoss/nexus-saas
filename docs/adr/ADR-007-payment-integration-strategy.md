# ADR-007 — Estratégia de integração de pagamentos

- **Status:** Proposto — **com detalhes do provedor não verificados** (ver seção final)
- **Data:** 2026-12-20
- **Capacidades afetadas:** Payment Processing; Plans, Subscriptions & Quotas; Web Frontend
- **Prioridade:** P0

## Contexto

A contratação do plano PRO exige pagamento confirmado por Pix, cartão de débito (com 3DS) ou
cartão de crédito, usando a API de Pedidos do PagBank em sandbox. Os riscos centrais são: ativar
o plano sem pagamento, cobrar duas vezes, aceitar notificação forjada, manipular o valor pelo
navegador e armazenar dados de cartão.

> A documentação oficial do PagBank (`developer.pagbank.com.br`) **não pôde ser consultada**
> nesta sessão. Tudo o que é específico do provedor neste ADR é hipótese a validar antes de
> qualquer implementação (microtarefa `PAY-00`). As decisões abaixo são independentes de
> provedor.

## Decisão

### 1. Porta e adapters

- Porta `PaymentGateway` na aplicação do módulo `payments`, com operações de criação de cobrança
  e de consulta autenticada de cobrança, expressas em tipos do domínio (`Money`,
  `PaymentMethod`, `ProviderReference`).
- `PagBankPaymentGateway`: adapter real, usado em homologação de sandbox.
- `SimulatedPaymentGateway`: adapter determinístico para desenvolvimento local e testes
  automatizados. Selecionado por configuração explícita e **impedido de ser ativado** no profile
  de produção.
- Um futuro adapter Cielo implementaria a mesma porta. Não será implementado sem necessidade de
  negócio.

### 2. Valor definido pelo backend

Preço, moeda e período do PRO vêm de um catálogo controlado pelo backend. A requisição do
navegador informa apenas plano e método. O valor é persistido em centavos inteiros (`long`);
`float` e `double` são proibidos.

### 3. Fluxo em três passos, sem transação aberta durante HTTP

1. **Transação 1** — validar que o solicitante é `OWNER`, aplicar idempotência
   (`Idempotency-Key` + hash do payload) e persistir o pagamento em `CREATED`.
2. **Chamada ao provedor** — fora de qualquer transação, com timeout e identificador
   correlacionável ao pagamento interno.
3. **Transação 2** — persistir a referência do provedor e o novo estado.

Resultado desconhecido (timeout, falha de rede, resposta perdida): o pagamento fica em
`PROCESSING` e é **reconciliado por consulta autenticada** antes de qualquer nova tentativa que
possa gerar outra cobrança.

### 4. Máquina de estados interna

`CREATED → AWAITING_PAYMENT → PROCESSING → CONFIRMED | DECLINED | EXPIRED | CANCELED`

Transições inválidas são rejeitadas pelo domínio. Estados terminais não regridem: uma
notificação fora de ordem ou repetida é absorvida sem efeito. A correspondência com os estados
oficiais do provedor fica isolada no adapter.

**Exceção que nunca é descartada em silêncio:** se a consulta autenticada mostrar que o provedor
recebeu o dinheiro de uma cobrança que localmente está `EXPIRED` ou `CANCELED` (por exemplo, um
Pix pago depois de o cliente trocar de método), o estado local não regride e o plano não é
ativado automaticamente, mas o fato é registrado como **divergência financeira**, com auditoria
e alerta operacional, para tratamento por runbook (ativação manual ou devolução).

### 5. Uma cobrança em aberto por tenant

Índice único parcial impede dois pagamentos não terminais para o mesmo tenant e plano.

| Pedido de nova cobrança quando já existe uma... | Comportamento |
|---|---|
| `CONFIRMED` com PRO vigente | Recusado (regra de nova contratação no ADR-012) |
| Em aberto, mesmo método | Devolve a cobrança existente (retomada após recarregar a página) |
| Em `AWAITING_PAYMENT`, método diferente | A existente é cancelada — também no provedor, se o contrato permitir — e a nova é criada |
| Em `PROCESSING` (resultado desconhecido) | Recusado até a reconciliação concluir |
| Terminal não confirmada (`DECLINED`, `EXPIRED`, `CANCELED`) | Nova cobrança permitida |

### 6. Notificação é gatilho, não evidência

O endpoint `/webhooks/payments/pagbank` é isolado (sem sessão, sem CSRF, corpo limitado):

1. Verifica a autenticidade pelo **mecanismo oficial do provedor**. Nenhum algoritmo de
   assinatura será inventado.
2. Localiza o pagamento por referência do provedor, por lookup restrito (ADR-002). O tenant vem
   dessa associação interna, nunca do payload.
3. **Consulta a cobrança no provedor, com credencial do Nexus.**
4. Só então compara: referência, identificador, valor, moeda e status.

Retorno do navegador, exibição do QR Code ou mensagem do JavaScript não ativam nada.

### 7. Ativação em uma transação

Lock em `usage` e no pagamento (ordem do ADR-006) → transição idempotente para `CONFIRMED` →
criação do período da assinatura PRO → atualização de entitlements → auditoria → commit. Uma
segunda confirmação encontra o pagamento em `CONFIRMED` e não produz efeito.

### 8. Reconciliação sem depender de webhook

Como notificações do sandbox exigem URL pública, o sistema não pode depender delas. A mesma
rotina de confirmação é acionada por: notificação; consulta de status feita pelo cliente
(com limitação de frequência); varredura periódica de pagamentos não terminais.

### 9. Dados de cartão

Captura e proteção pelo mecanismo oficial do provedor no navegador. O backend recebe apenas o
artefato protegido, repassa ao provedor e **não persiste nem registra** número de cartão, CVV ou
o próprio artefato. Não se alega certificação PCI DSS. O enquadramento de escopo PCI será
documentado quando o mecanismo do provedor for verificado.

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Checkout hospedado pelo provedor (redirect) | Menor escopo de dados de cartão; menos código | Jornada fora do produto; menor controle da experiência exigida | Avaliar como contingência se a integração transparente esbarrar em limitação de sandbox |
| Confiar no payload do webhook | Simples | Notificação forjada ativa plano | Inaceitável |
| Ativar no retorno do navegador | Experiência imediata | Cliente controla a evidência | Inaceitável |
| Dois provedores desde o início | Redundância | Dobro de homologação sem demanda | Porta permite adicionar depois |
| Chamada ao provedor dentro da transação | Código linear | Conexões presas em timeout; estado perdido em rollback | Proibido (ADR-006) |
| Assinatura recorrente no provedor | Renovação automática | Fora do escopo: contratação é por período, sem renovação | Evolução futura |

## Consequências

- Positivas: o plano só é ativado com evidência obtida pelo próprio backend; falhas parciais são
  recuperáveis; o domínio não conhece o provedor.
- Negativas: uma consulta extra ao provedor por confirmação; latência entre o pagamento e a
  ativação quando não há notificação; necessidade de rotina de reconciliação e de sua operação.
- Não coberto no P0: estorno e chargeback (comportamento definido no ADR-012, implementação
  posterior).

## Invariantes e impacto de mudança

| Mudança | Consequência | Proteção |
|---|---|---|
| Ativar com base no payload da notificação | Plano ativado por requisição forjada | Testes: notificação inválida; valor divergente; moeda divergente; cobrança de outro tenant |
| Aceitar valor vindo do cliente | Contratação por valor arbitrário | Teste de requisição com campo de valor adulterado |
| Remover o índice de cobrança em aberto | Pagamento duplicado por clique duplo | Testes de clique duplo e de idempotência concorrente |
| Repetir a criação após timeout sem consultar | Duas cobranças para a mesma contratação | Teste de recuperação após resposta perdida |
| Permitir regressão de estado terminal | Notificação antiga desfaz uma confirmação | Teste de notificação fora de ordem |
| Ignorar pagamento recebido para cobrança `EXPIRED`/`CANCELED` | Cliente paga e não recebe nem plano nem devolução | Teste de confirmação tardia que verifica o registro da divergência |
| Registrar corpo de requisição de cartão em log | Exposição de dados de cartão | Teste de redação de logs; revisão |

## Itens não verificados (bloqueiam a implementação do adapter PagBank)

Nenhum destes pontos foi confirmado na documentação oficial:

1. URLs base de sandbox e produção; endpoints de criação e consulta de pedido e de cobrança.
2. Forma de autenticação das requisições.
3. Contrato do Pix (campos, validade, onde vêm QR Code e "copia e cola").
4. Mecanismo de proteção de dados de cartão no navegador.
5. Fluxo de 3DS para débito: obrigatoriedade, chamadas do SDK, tratamento do desafio.
6. Lista oficial de estados de cobrança e seu significado → mapeamento para os estados internos.
7. Mecanismo oficial de autenticidade das notificações e política de reenvio.
8. Existência de idempotência nativa na API.
9. Cartões de teste, simulação de Pix pago e limitações do sandbox.
10. Endpoints de cancelamento e estorno; notificação de disputas.
11. Requisitos de homologação para produção.

Pré-requisitos externos: conta e token de sandbox do PagBank fornecidos pelo responsável pelo
projeto por variável de ambiente (nunca no repositório); liberação de rede para os hosts de
documentação e de sandbox; URL pública temporária para testar notificações.

## Referências

- PagBank — Pedidos e pagamentos: https://developer.pagbank.com.br/docs/pedidos-e-pagamentos-order
  (não consultada)
- Cielo — API E-commerce:
  https://docs.cielo.com.br/atendimento/docs/o-que-%C3%A9-a-api-e-commerce-cielo (não consultada)
