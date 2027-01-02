# ADR-007 — Estratégia de integração de pagamentos

- **Status:** Proposto, aguardando aceite formal (`GOV-11`) — contrato do provedor **validado
  documentalmente em 2026-12-20** e **reconferido em 2026-12-29**; **homologação em sandbox
  pendente** (ver "Validação documental do contrato PagBank"). Conciliado em 2026-12-29 com as
  decisões financeiras do responsável (`GOV-38`, `GOV-39` e `GOV-40`)
- **Data:** 2026-12-20
- **Capacidades afetadas:** Payment Processing; Plans, Subscriptions & Quotas; Web Frontend
- **Prioridade:** P0

## Contexto

A contratação do plano PRO exige pagamento confirmado por Pix, cartão de débito (com 3DS) ou
cartão de crédito, usando a API de Pedidos do PagBank em sandbox. Os riscos centrais são: ativar
o plano sem pagamento, cobrar duas vezes, aceitar notificação forjada, manipular o valor pelo
navegador e armazenar dados de cartão.

> A documentação oficial do PagBank (`developer.pagbank.com.br`) foi consultada em 2026-12-20
> (microtarefa `PAY-00`). O que ela estabelece, o que é inferência e o que continua sem prova
> está na seção "Validação documental do contrato PagBank". **Nenhuma chamada às APIs do
> PagBank foi feita e nenhuma credencial foi configurada**: a integração não está homologada.
> As decisões 1 a 9 continuam independentes de provedor; os ajustes que a documentação impôs
> estão marcados como "Ajuste após a validação documental". As seções 10 e 11 registram duas
> decisões do responsável pelo projeto, de 2026-12-20 (`GOV-19` e `GOV-20`), aplicadas ao
> contrato do PagBank; a implementação de ambas fica na capacidade de checkout. A seção 12 traz as
> decisões financeiras de 2026-12-27 (`GOV-38` e `GOV-39`) aplicadas a este desenho.

## Decisão

### 1. Porta e adapters

- Porta `PaymentGateway` na aplicação do módulo `payments`, com operações de criação de cobrança
  e de consulta autenticada de cobrança, expressas em tipos do domínio (`Money`,
  `PaymentMethod`, `ProviderReference`).
- `PagBankPaymentGateway`: adapter real, usado em homologação de sandbox.
- `SimulatedPaymentGateway`: adapter determinístico para desenvolvimento local e testes
  automatizados. Selecionado por configuração explícita e **impedido de ser ativado** em produção.

**Como ficou na implementação (`PAY-03`, 2026-12-29).** Três precisões, sem mudar a decisão:

- **A resposta da criação tem cinco casos, e não três.** Além de aceita (à espera do pagador ou em
  processamento), recusada e desconhecida, existe a **certamente não criada**: o provedor não chegou a
  receber o pedido. Ela libera a organização na hora; tratá-la como desconhecida a bloquearia sem motivo,
  e o contrário cobraria duas vezes. Na dúvida, o adapter responde desconhecida.
- **O impedimento do provedor simulado não depende de um profile.** O projeto não tem um profile de produção,
  e um profile copiado por engano não falha. A aplicação **não sobe** com o provedor simulado se o endereço
  público dela, para onde o login redireciona, não for desta máquina ou de um nome que nunca existe na rede
  pública. Sem configuração, não há provedor nenhum, e contratar responde `503`.
- **Repetir a chamada com a mesma chave é trabalho do adapter real**, dentro da requisição original (seção 3).
  O caso de uso pede uma vez e trata a resposta que não veio como desconhecida.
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
3. **Transação 2** — persistir a referência do provedor e o novo estado. Se uma notificação já tiver
   mudado o pagamento, a resposta é aplicada sobre o que ele é agora. Se o banco não a aceitar, a
   resposta HTTP não diz "nada foi alterado", porque algo mudou no provedor
   (`payment.result_not_stored`), e o pagamento em `CREATED` bloqueia outra cobrança.

Se o banco não confirmar a transação 1, a aplicação não sabe se o pagamento foi gravado: responde
`500 platform.outcome_unknown` e não pede a cobrança ao provedor (`R-19`).

Resultado desconhecido (timeout, falha de rede, resposta perdida): o pagamento fica em
`PROCESSING` e é **reconciliado** antes de qualquer nova tentativa que possa gerar outra
cobrança.

**Ajuste após a validação documental.** A premissa original ("reconciliar por consulta
autenticada usando a referência interna") não se sustenta sozinha: as consultas documentadas
exigem o identificador gerado pelo PagBank (`GET /orders/{order_id}`,
`GET /orders?charge_id=...`, `GET /charges/{charge_id}`) e **não foi localizada consulta por
`reference_id`**. Se a resposta da criação se perde, o Nexus ainda não tem esse identificador.
A recuperação passa a ser, nesta ordem:

1. Antes da chamada, persistir o `reference_id` enviado (o identificador interno do pagamento,
   até 64 caracteres). A chave de idempotência enviada ao provedor deriva desse identificador, então
   não precisa de coluna própria (`PAY-02`); o formato aceito é uma das provas em sandbox.
2. Repetir **a mesma requisição com a mesma chave de idempotência**, com número limitado de
   tentativas e **somente dentro da requisição original**. Resposta de sucesso devolve os
   identificadores e o fluxo segue normalmente.
3. Resposta `409` com erro `40005 idempotency_key_in_use` indica que o provedor conhece a
   chave, mas não devolve o pedido: aguardar a notificação, cujo payload traz `id`,
   `reference_id` e `charges[].id`.
4. Sem identificador depois de esgotadas as tentativas e de um prazo de espera configurável
   pela notificação: o pagamento permanece em `PROCESSING`, novas cobranças do tenant continuam
   bloqueadas e um alerta operacional aciona o runbook (verificação manual no painel do
   provedor). Nunca criar outra cobrança às cegas.

**Limite da repetição (corrigido em 2026-12-29).** O passo 2 não serve para a rotina periódica nem
para depois de uma queda da aplicação. Repetir a mesma requisição exige os mesmos dados, e o documento
do pagador e o cartão cifrado existem apenas em memória, durante a requisição original (seção 10).
Guardá-los para poder repetir seria trocar uma regra de privacidade por conveniência, e por isso está
fora de questão. O que sobra depois que a requisição termina:

| Meio | O que pode ter acontecido no provedor | Como o caso se resolve |
|---|---|---|
| Pix | A cobrança pode existir, mas o QR Code nunca chegou a ninguém: a resposta que o trazia se perdeu | A notificação de cancelamento traz os identificadores. Se ela não vier, passada a validade com uma margem de **dois minutos** o pagamento vai a `EXPIRED` e a organização é liberada (**inferência de desenho**, fixada no `PAY-06`). Se ainda assim houver dinheiro, vale a regra de divergência da seção 4 |
| Cartão | A cobrança pode ter sido **paga** no mesmo instante | Só a notificação ou a verificação manual respondem. Permanece em `PROCESSING`, bloqueado, com alerta e runbook. Nenhum prazo libera a organização sozinho |

Um pagamento que a queda deixou em `CREATED` só sai desse estado quando há o que registrar, e passa primeiro
por `PROCESSING`: daqui não dá para saber se o provedor chegou a ser chamado, e `CREATED` não vai direto a um
estado que dependa dessa resposta. É o que acontece com o Pix ao expirar. O cartão continua em `CREATED`, que
bloqueia outra cobrança tanto quanto `PROCESSING`.

O comportamento real da idempotência em `POST /orders` (header aceito, resposta repetida ou
`409`, janela de retenção) **precisa ser provado em sandbox**: a página de referência do endpoint
não declara o header. Esta é a principal incerteza técnica remanescente do desenho.

**Como ficou (`PAY-07`, 2026-12-31).** O passo 2 **não foi ligado**: a chave vai no header, mas a requisição não é
repetida, porque sem a prova uma repetição poderia fazer uma segunda cobrança. O passo 3 também: o `40005` é uma dúvida,
e não uma recusa. O que vale como "não foi criada" está fechado numa lista: a conexão que não se abriu, a credencial
recusada e os erros que a documentação descreve como anteriores à cobrança, venham com `400` ou com `429`, pelo código
ou, no formato em que ele é opcional, pelo nome do motivo. Tudo o mais é desconhecido. Se a resposta traz uma cobrança diferente da que uma notificação já ligou ao pagamento, a segunda é anotada
e perguntada, e o pagamento fica com a primeira. Desenho em [pagamentos](../architecture/PAYMENTS.md), seção 2.7.

### 4. Máquina de estados interna

`CREATED → AWAITING_PAYMENT → PROCESSING → CONFIRMED | DECLINED | EXPIRED | CANCELED`

Os sete estados e o caráter terminal dos quatro últimos foram aprovados pelo responsável em
2026-12-27; a tabela completa de transições está em
[máquinas de estado](../architecture/data/state-machines.md), seção 2. Transições inválidas são
rejeitadas pelo domínio. Estados terminais não regridem: uma notificação fora de ordem ou repetida
é absorvida sem efeito, exceto a recusa ou o cancelamento de um pagamento `CONFIRMED`, que é uma
reversão e não uma repetição. A correspondência com os estados oficiais do provedor fica isolada no
adapter.

Correspondência com os estados oficiais de `charges[].status` (lista da página "Objeto Order"):

| Estado PagBank | Significado documentado | Estado interno |
|---|---|---|
| `WAITING` | Cobrança aguardando pagamento | Pix: `AWAITING_PAYMENT`, com o prazo que o provedor devolver. Cartão: `PROCESSING` — não esperado, porque a cobrança do cartão não espera ninguém; o identificador é gravado mesmo assim |
| `IN_ANALYSIS` | Cartão de crédito em análise de risco pelo PagBank | `PROCESSING` |
| `AUTHORIZED` | Cobrança pré-autorizada (não capturada) | `PROCESSING` — não esperado com `capture: true`; nunca ativa o plano |
| `PAID` | Cobrança paga (capturada) | `CONFIRMED`, somente após conferir referência, valor, moeda e `amount.summary.paid` |
| `DECLINED` | Negada pelo PagBank ou pelo emissor | `DECLINED` |
| `CANCELED` | Cobrança cancelada | Antes de paga: `EXPIRED` se a validade local venceu sem pedido de cancelamento do Nexus; `CANCELED` nos demais casos. Depois de `CONFIRMED`: reversão (ADR-012), fora do P0 |
| Qualquer outro valor | — | Mantém `PROCESSING`, registra alerta; nunca presume aprovação |

O PagBank **não tem estado de expiração**: o Pix não pago até a validade é cancelado
automaticamente (`CANCELED`) e gera notificação de cancelamento. `EXPIRED` é, portanto, um
estado derivado pelo Nexus (inferência de desenho, não estado oficial). `CREATED` também não tem
correspondente no provedor.

**Exceção que nunca é descartada em silêncio:** se a consulta autenticada mostrar que o provedor
recebeu o dinheiro de uma cobrança que localmente está `EXPIRED` ou `CANCELED` (por exemplo, um
Pix pago no último instante e só informado depois da margem), o estado local não regride e o plano não é
ativado automaticamente, mas o fato é registrado como **divergência financeira**, com auditoria
e alerta operacional, para tratamento por runbook (ativação manual ou devolução).

### 5. Uma cobrança em aberto por tenant

Índice único parcial impede dois pagamentos não terminais para o mesmo tenant. A regra é por
organização, e não por plano: só o PRO é pago, e um segundo plano pago não pode abrir uma segunda
cobrança por acidente.

| Pedido de nova cobrança quando já existe uma... | Comportamento |
|---|---|
| `CONFIRMED` com PRO vigente | Recusado (regra de nova contratação no ADR-012) |
| Em aberto, mesmo método | Devolve a cobrança existente (retomada após recarregar a página) |
| Em aberto, método diferente | O provedor é consultado sobre a existente, e a compra é decidida de novo sobre o que ficou gravado: ver a regra abaixo |
| Terminal não confirmada (`DECLINED`, `EXPIRED`, `CANCELED`) | Nova cobrança permitida |

**Trocar de método com uma cobrança em aberto** (`R-20`, encontrado no `PAY-03`; aprovado com garantias pelo
responsável em 2026-12-30, `GOV-43` no [checklist](../PROJECT_CHECKLIST.md#decisões-tomadas)). A primeira versão
cancelava o Pix só deste lado. Quem troca de método pode ter acabado de pagar o Pix, sem que a confirmação tenha
chegado, e o código dele continua podendo ser pago depois: se o cartão passasse, o cliente pagaria duas vezes. A regra
agora vale para qualquer método, inclusive os que vierem depois:

1. A primeira transação encontra a cobrança em aberto e termina. **Nenhuma cobrança é cancelada por um pedido de
   compra.**
2. Sem transação aberta, o provedor é consultado pelo identificador original, pelo mesmo caminho que confirma qualquer
   pagamento. Uma consulta por requisição.
3. A compra é decidida outra vez, uma única vez, sobre o que ficou **gravado**, e não sobre o que a consulta respondeu:

| O que o provedor mostrou | O que acontece |
|---|---|
| Paga | O plano é ativado pela cobrança original; a nova é recusada (`409 payment.plan_already_in_force`) |
| Recusada, cancelada, ou Pix sem pagamento depois da validade e da margem de dois minutos | A existente é encerrada e a nova cobrança é feita |
| Ainda sem pagamento | A nova é recusada (`409 payment.in_progress`). **"Pendente" não garante que ela nunca será paga** |
| Sem resposta, desconhecida, ou de outro valor | A nova é recusada; a consulta seguinte já está marcada na reconciliação, e um valor divergente fica registrado |
| Não há por que consultar: a referência nunca chegou | A nova é recusada sem consulta; a reconciliação decide, porque é ela que sabe se o provedor anunciou alguma cobrança |
| Como sendo de outro pagamento | Defeito do adaptador ou do provedor, e não uma resposta: a consulta falha (`500`), nada é cobrado nem encerrado, e o erro se repete até ser investigado |

**Uma cobrança que o provedor anunciou e pela qual ainda não respondeu impede qualquer nova cobrança**, mesmo sem
pagamento em aberto (`409 payment.in_progress`). A criação repetida pode ter feito duas cobranças para o mesmo
pagamento: a primeira recusada encerra o pagamento, e a segunda, já anunciada, pode ter sido paga. Conta a cobrança que
não é a que o pagamento conhece, e a de um pagamento `EXPIRED`, que é o único fim decidido pelo relógio e não pelo
provedor. A reconciliação pergunta por ela em segundos; sem resposta, deixa de impedir depois de 24 horas, a mesma
espera do dinheiro atrasado. Divergências já registradas não impedem uma nova compra: o dinheiro delas já é conhecido e
espera a devolução.

Se a consulta foi feita e o banco para de responder antes da segunda decisão, a resposta é
`503 payment.purchase_not_decided`, e não a geral, que diria que nada foi alterado.

**Por que esperar, em vez de cancelar no provedor.** O contrato documentado não oferece a invalidação de uma cobrança
Pix ainda não paga: `POST /charges/{charge_id}/cancel` é descrito para desfazer uma pré-autorização ou devolver um
pagamento capturado, a resposta de um Pix em `WAITING` não traz o link de cancelamento (só a de uma cobrança `PAID` o
traz), e a página do Pix diz que o não pago é cancelado automaticamente ao vencer. Foi escolhida a alternativa
conservadora que a decisão já previa: aguardar o vencimento confirmado. Se o sandbox mostrar que existe uma
invalidação, ela entra no passo 2, antes de decidir (`EXT-03`).

**Consequência para quem compra.** Quem gerou um Pix e mudou de ideia espera até cerca de 32 minutos (validade de 30
minutos mais a margem) para usar outro método. A página precisa mostrar esse prazo, que a API já devolve
(`expiresAt`). **No boleto essa espera seria de dias:** a política de vencimento e de troca do boleto é uma decisão
comercial a tomar antes de oferecê-lo (`GOV-44`, `PAY-12`).

### 6. Notificação é gatilho, não evidência

O endpoint `/webhooks/payments/pagbank` é isolado (sem sessão, única operação dispensada de CSRF, corpo limitado):

1. Verifica a autenticidade pelo **mecanismo oficial do provedor**, sobre o corpo bruto da
   requisição, antes de qualquer parse. Nenhum algoritmo de assinatura será inventado.
2. Localiza o pagamento por lookup restrito (ADR-002), pelo identificador do provedor ou, quando
   ele ainda é desconhecido, pelo `reference_id` (identificador interno enviado na criação). O
   tenant vem dessa associação interna, nunca do payload.
3. **Consulta a cobrança no provedor, com credencial do Nexus.**
4. Só então compara: referência, identificador, valor, moeda e status.

Retorno do navegador, exibição do QR Code ou mensagem do JavaScript não ativam nada.

**Ajuste após a validação documental.** A documentação descreve **dois** mecanismos oficiais de
autenticidade, e nenhum deles é HMAC:

- **Modelo referenciado pela página de webhooks da API de Pedidos:** header
  `x-authenticity-token` com o hexadecimal de `SHA-256("{token}-{payload}")`, em que `token` é o
  token da conta e `payload` é o corpo exatamente como recebido. É um hash simples com segredo
  compartilhado.
- **Modelo novo (API de Notificação):** header `x-payload-signature` com uma ou mais assinaturas
  `SHA256withECDSA` em Base64 sobre o corpo bruto, verificadas com a chave pública de tipo
  `webhook` obtida no endpoint de chaves públicas. A própria página chama o primeiro de "modelo
  anterior" e orienta a não usar o token da conta no cálculo.

A documentação da API de Pedidos, a que usamos, aponta o primeiro; o segundo pertence à API de
Notificação. A instalação declara **um** mecanismo, e notificação sem a prova dele é rejeitada: aceitar
qualquer um dos dois deixaria a decisão com o mais fraco. Qual acompanha de fato as notificações
configuradas por `notification_urls` **só pode ser confirmado em
sandbox**. A fragilidade do modelo anterior (quem conhece o token forja a assinatura) é mais uma
razão para manter a regra desta seção: a notificação dispara a consulta, não ativa o plano.

Eventos posteriores ao pagamento (saldo disponível, devolução, cancelamento, retenção por
disputa) chegam **na mesma URL em outro formato** (`notificationCode` e `notificationType`, sem
JSON). O endpoint reconhece esse corpo sem falhar; no P0 ele é contado e registrado, sem efeito no
plano (ADR-012), e a resposta segue a mesma regra das outras mensagens: sem prova, `401`.

**Como ficou (`PAY-05`, 2026-12-30).** Os dois mecanismos estão implementados, e vale só o que
`NEXUS_PAGBANK_NOTIFICATION_PROOF` nomeia; o padrão é nenhum, e toda notificação é recusada com `401`. Escolher um sem a
credencial dele impede a aplicação de subir. Cinco pontos do desenho acima ficaram mais precisos:

- **O endpoint não consulta o provedor.** Ele anota a cobrança anunciada e antecipa a consulta que a rotina de
  reconciliação faz (seção 8). Consultar dentro da requisição faria a resposta esperar por quem a enviou, e uma rajada de mensagens viraria
  uma rajada de consultas. O tempo que o provedor aguarda e o que ele reenvia não são publicados.
- **Nada da mensagem é comparado.** Dela saem os dois identificadores; estado, valor e moeda vêm só da consulta.
- **Não há tabela de eventos.** A mensagem oficial não traz identificador de evento. A linha gravada é a da cobrança
  anunciada (`payment_notifications`), e a repetição não tem efeito porque a confirmação é idempotente.
- **A referência de cada pagamento no provedor é o identificador do pedido** (`ORDE_…`), que está no topo da mensagem e
  serve à consulta `GET /orders/{order_id}`. É esse que o adapter grava, e não o da cobrança (`CHAR_…`). Uma mensagem sobre
  outra coisa é respondida com `204` e não provoca nada.
- **Uma cobrança anunciada segura o vencimento de um Pix que não conhece a sua** (seção 3), porque o dinheiro pode estar
  nela. Por um dia: depois disso ele vence só pelo relógio, como previsto, e o que aparecer é dinheiro atrasado.

Nada disso foi provado no provedor: as provas usam chaves geradas pelos testes e o formato da documentação. Desenho em
[pagamentos](../architecture/PAYMENTS.md), seção 4.8.

### 7. Ativação em uma transação

Lock em `usage` e no pagamento (ordem do ADR-006) → transição idempotente para `CONFIRMED` →
criação do período da assinatura PRO → atualização de entitlements → auditoria → commit. Uma
segunda confirmação encontra o pagamento em `CONFIRMED` e não produz efeito.

### 8. Reconciliação sem depender de webhook

A URL de notificação é informada em `notification_urls` na criação do pedido (uma única URL;
HTTPS recomendado) e precisa ser alcançável pelo provedor, o que um ambiente de desenvolvimento
local não oferece (inferência; a documentação não trata do assunto). A política de reenvio
também não foi localizada. Por isso o sistema não pode depender de notificações. A mesma
rotina de confirmação é acionada por: notificação; consulta de status feita pelo cliente
(com limitação de frequência); varredura periódica de pagamentos não terminais.

**Como ficou (`PAY-06`, 2026-12-29).** A varredura roda dentro da aplicação, a cada dez segundos, e trata até
vinte pagamentos por rodada. Cada pagamento tem a sua próxima consulta marcada no banco, e quem a pega a remarca
**antes** de chamar o provedor: duas instâncias nunca pegam a mesma, e uma queda no meio só adia a seguinte. O
intervalo cresce com a idade do pagamento, de um minuto a uma hora, e não há limite de tentativas enquanto não
houver desfecho. A leitura feita pelo cliente não consulta o provedor: ela antecipa a próxima consulta, com pausa
mínima de quinze segundos. Uma notificação também a antecipa, com a mesma pausa (`PAY-05`). Um Pix encerrado sem pagamento ainda é consultado até 24 horas depois da validade, para
achar dinheiro tardio. Desenho em [pagamentos](../architecture/PAYMENTS.md), seção 4.

### 9. Dados de cartão

Captura e proteção pelo mecanismo oficial do provedor no navegador. O backend recebe apenas o
artefato protegido, repassa ao provedor e **não persiste nem registra** número de cartão, CVV ou
o próprio artefato. Não se alega certificação PCI DSS.

**Detalhamento após a validação documental.**

- O SDK JavaScript do PagBank (`PagSeguro.encryptCard`) cifra os dados do cartão no navegador
  com a chave pública da conta (RSA, sem chamada a servidor) e devolve `encryptedCard`, enviado
  em `charges[].payment_method.card.encrypted`. Cada cartão cifrado serve para **uma única
  tentativa** e vale 48 horas.
- No débito, o mesmo SDK executa a autenticação 3DS no navegador (`PagSeguro.setUp` com uma
  sessão criada pelo backend, depois `PagSeguro.authenticate3DS`) e devolve um identificador
  enviado em `authentication_method` (`type: THREEDS`). O backend só cria a sessão e repassa o
  identificador.
- O backend do Nexus **não aceita** os campos de cartão em claro que a API também oferece
  (`card.number`, `security_code`): esse caminho é o de integradores com certificação própria e
  está fora do escopo.
- A documentação afirma que a cifragem no navegador reduz o escopo PCI do integrador. O Nexus
  não faz nenhuma afirmação de conformidade a partir disso; o enquadramento formal continua
  pendente e depende de avaliação especializada.
- O SDK é um script de terceiro carregado na página de checkout. A documentação orienta **não
  restringir domínios** durante o desafio 3DS, porque os endereços variam conforme o emissor.
  Essa orientação **não é adotada como está**: a política de conteúdo do checkout foi decidida
  em 2026-12-20 (`GOV-20`) e está na seção 11, com o que a documentação confirma e o que ela
  deixa sem resposta.

**Como ficou o crédito (`PAY-08`, 2026-12-31).** O backend entrega à página a chave pública da conta, que lê do provedor e
guarda por uma hora, ou por um dia se ele parar de entregá-la. Recebe da página o cartão cifrado com o nome do portador. O
que tem forma de cartão em claro é recusado sem ser repetido. O pedido vai à vista, com captura imediata e sem guardar o
cartão no provedor. Criar a chave é uma mudança na conta e não é feito pela aplicação: está no
[passo a passo do sandbox](../operations/PAGBANK_SANDBOX.md). A documentação põe o nome do portador em dois lugares;
seguimos a referência da API (`card.holder.name`), a provar no sandbox. O nome que aparece na fatura (`soft_descriptor`)
não é enviado, porque não foi definido. Desenho em [pagamentos](../architecture/PAYMENTS.md), seção 2.8.

**Como ficou o débito (`PAY-09`, 2027-01-02).** O backend abre a sessão do 3DS e, na compra, recebe o identificador da
autenticação junto do cartão cifrado. Ele confere a forma, e não o resultado, que só o PagBank conhece. O pedido segue o
exemplo do 3DS do próprio PagBank: sem `eci`, sem parcelamento e sem captura. O meio vem desligado até a `GOV-22`. Desenho em
[pagamentos](../architecture/PAYMENTS.md), seção 2.9.

### 10. Dados do pagador — minimização (decidido em 2026-12-20, `GOV-19`)

O Nexus coleta do pagador **somente** os campos que o contrato oficial do provedor exige para o
meio de pagamento escolhido, e não persiste dado pessoal sem finalidade definida. O que a
conciliação precisa, e só isso, é guardado: identificadores do provedor (pedido e cobrança),
referência interna, valor, moeda, meio de pagamento, estado e datas. Nenhuma coluna de
`payments`, das tabelas de histórico e de divergências ou de `payment_notifications` recebe dado do pagador
([modelo relacional](../architecture/data/relational-model.md)); quem solicitou a contratação é
identificado pelo usuário interno (`requested_by`), não por dado digitado no checkout.

Regras que valem para todas as linhas das tabelas abaixo:

- **Finalidade:** única — criar a cobrança ou autenticar o pagador no provedor. Nenhum uso
  secundário (perfil, marketing, análise).
- **Retenção:** "não retido" significa que o dado existe apenas em memória, durante a
  requisição que o repassa ao provedor. Não vai para tabela, cache, fila, evento, sessão,
  arquivo nem armazenamento do navegador.
- **Proteção:** trafega somente por HTTPS e somente no corpo da requisição (nunca em URL ou
  query string); é campo marcado como sensível no DTO de transporte, fora de `toString`, de
  mensagens de validação e de Problem Details.
- **Log e auditoria:** nunca registrado em log, auditoria, métrica, trace ou mensagem de erro. A
  auditoria da contratação registra quem solicitou, quando, o resultado e o identificador interno do
  pagamento; o meio e o valor ficam no próprio pagamento. Se uma tela precisar reapresentar o dado, somente em forma
  mascarada; o P0 não prevê reapresentação, porque o dado não é guardado.
- **Payload do provedor:** respostas e notificações do provedor devolvem os dados do cliente
  (`customer`, com documento completo) e, no Pix pago, os do pagador (`pix.holder`, com nome e
  documento mascarado) ([R8], [R9]). O adapter extrai apenas os campos de conciliação; o payload
  bruto não é persistido nem registrado.

"Exigido?" usa a convenção desta ADR: **Fato** quando a referência marca o campo como
obrigatório; quando não marca, o texto é "não estabelecido nas referências consultadas;
confirmar em sandbox", e o campo **não é coletado** até a prova.

**Todos os meios (criação do pedido, `POST /orders`, feita pelo backend)**

| Campo | Exigido pelo contrato do provedor? | Coletado pelo Nexus? | Persistido? | Finalidade | Retenção | Proteção | Log e auditoria |
|---|---|---|---|---|---|---|---|
| `customer.tax_id` (CPF ou CNPJ do pagador) | Fato: obrigatório ([R7], [R8]) | Sim, no formulário do checkout; trafega pelo backend | Não | Criar o pedido | Não retido | Regras comuns | Nunca; mascarado se reapresentado |
| `customer.name`, `customer.email` | Não estabelecido nas referências consultadas; confirmar em sandbox ([R7] não os marca como obrigatórios; os exemplos os enviam) | Não, até a prova em sandbox | Não | Criar o pedido, se exigido | Não retido | Regras comuns | Nunca |
| `customer.phones`, `shipping` | Não estabelecido nas referências consultadas; confirmar em sandbox ([R7] não os marca como obrigatórios no pedido; os exemplos enviam telefone) | Não, até a prova em sandbox | Não | — | — | — | — |

**Pix**

| Campo | Exigido pelo contrato do provedor? | Coletado pelo Nexus? | Persistido? | Finalidade | Retenção | Proteção | Log e auditoria |
|---|---|---|---|---|---|---|---|
| Dados do pagador além de `customer.tax_id` | Nenhum campo adicional marcado como obrigatório ([R7], [R9]) | Não | Não | — | — | — | — |
| `pix.holder` (nome e documento mascarado de quem pagou), devolvido pelo provedor | Não é entrada: vem na consulta e na notificação da cobrança paga ([R8], [R9]) | Recebido, não solicitado | Não | Nenhuma no P0 | Não retido | Descartado pelo adapter | Nunca |

**Cartão de crédito**

| Campo | Exigido pelo contrato do provedor? | Coletado pelo Nexus? | Persistido? | Finalidade | Retenção | Proteção | Log e auditoria |
|---|---|---|---|---|---|---|---|
| Número, validade e código de segurança | Fato: entradas de `PagSeguro.encryptCard` ([R10]) | Digitados na página de checkout e entregues ao SDK; **nunca enviados ao backend** | Não | Cifrar o cartão no navegador | Não retido (memória da página) | Seção 9; o backend rejeita esses campos | Nunca |
| Nome do portador (`holder` / `card.holder.name`) | Fato: entrada de `encryptCard` ([R10]) e obrigatório no pedido com cartão cifrado ([R7]) | Sim; trafega pelo backend na criação do pedido | Não | Cifrar o cartão e criar a cobrança | Não retido | Regras comuns | Nunca |
| `card.encrypted` (cartão cifrado) | Fato ([R7], [R10]) | Gerado pelo SDK; trafega pelo backend | Não | Criar a cobrança | Não retido | Seção 9 | Nunca |
| `card.holder.tax_id` (documento do portador) | Não estabelecido nas referências consultadas; confirmar em sandbox ([R7] não o marca como obrigatório) | Não, até a prova em sandbox | Não | — | — | — | — |

**Cartão de débito com 3DS** (além das linhas do cartão de crédito)

| Campo | Exigido pelo contrato do provedor? | Coletado pelo Nexus? | Persistido? | Finalidade | Retenção | Proteção | Log e auditoria |
|---|---|---|---|---|---|---|---|
| Nome e e-mail do comprador | Fato: obrigatórios em `PagSeguro.authenticate3DS` ([R11]) | Sim, na página de checkout; entregues ao SDK | Não | Autenticação 3DS pelo emissor | Não retido | Regras comuns | Nunca |
| Telefone do comprador (ao menos um `MOBILE`: DDI, DDD, número) | Fato: obrigatório em `authenticate3DS` ([R11]) | Sim, na página de checkout; entregue ao SDK | Não | Autenticação 3DS | Não retido | Regras comuns | Nunca |
| Endereço de cobrança (rua, número, cidade, estado, país, CEP; complemento opcional) | Fato: `billingAddress` ou `shippingAddress`, ao menos um ([R11]) | Sim, somente o de cobrança; entregue ao SDK | Não | Autenticação 3DS | Não retido | Regras comuns | Nunca |
| Endereço de entrega | Alternativa ao de cobrança ([R11]); o Nexus não entrega produto físico | Não | Não | — | — | — | — |
| Identificador da autenticação (`authentication_method.id`) | Fato: `authentication_method` é obrigatório no débito ([R7], [R11]) | Devolvido pelo SDK; trafega pelo backend | Não | Criar a cobrança | Não retido | Regras comuns | Não é dado pessoal; ainda assim não registrado |

Inferências de desenho e pontos em aberto:

- Os dados exigidos só pelo 3DS (nome, e-mail, telefone e endereço) são consumidos pelo SDK no
  navegador. **Inferência:** eles não precisam trafegar pelo backend do Nexus. Só o sandbox
  mostra se a criação do pedido de débito exige repetir algum deles em `customer`.
- O hash de payload usado na idempotência (`payload_hash`) não pode ser calculado sobre dado do
  pagador em claro: um CPF tem entropia baixa e um hash simples dele é reversível por força
  bruta. O hash cobre plano e meio de pagamento, e mais nada (fixado no `PAY-02`,
  `PurchaseFingerprint`).
- **Retenção do registro de pagamento** (identificadores, valor, estado e datas, sem dado do
  pagador): nenhum registro é excluído durante a homologação (`GOV-39`). O prazo definitivo é
  decisão pendente, exigida antes de qualquer produção. O provedor mantém a cópia dele sob as
  regras dele ([R28] cita consulta por até 36 meses).
- Esta seção registra minimização de dados. Não é afirmação de conformidade com nenhuma norma
  ou lei.

### 11. Política de conteúdo do checkout (decidido em 2026-12-20, `GOV-20`)

A política de conteúdo restritiva do [ADR-010](ADR-010-framework-free-frontend.md) é
preservada:

1. **Somente a rota de checkout** recebe uma política dedicada e mínima. Todas as outras rotas
   mantêm a política estrita (`default-src 'self'`).
2. Nenhuma fonte curinga (`*`, nem esquema isolado como `https:`, que equivale a curinga),
   nenhum `'unsafe-inline'` e nenhum `'unsafe-eval'` como solução genérica para integrar o
   checkout.
3. Cada origem do provedor é listada **explicitamente, por diretiva**: `script-src` para o SDK,
   `connect-src` para as chamadas que o SDK faz, `frame-src` para os quadros do desafio 3DS e
   `form-action` se o fluxo 3DS enviar formulários.
4. A lista de origens usa **somente o que a documentação oficial afirma**. O que ela não afirma
   é observado em sandbox com a política em modo somente-relatório
   (`Content-Security-Policy-Report-Only`) antes de ser imposto.
5. A política **está implementada para o Pix e o cartão de crédito** (`WEB-09`). O acréscimo é um só,
   em `script-src`, e é mais estreito do que a origem: o **arquivo exato** da biblioteca, e não o host,
   para que outro script do mesmo endereço continue bloqueado. Ele só existe quando o provedor em uso
   precisa da biblioteca; com o provedor simulado, `/checkout` recebe a política de todas as páginas. Se
   a biblioteca carrega outros arquivos, só o sandbox mostra (`EXT-03`): nesse caso o navegador os
   bloqueia e o cartão fica indisponível, sem afrouxar nada. O 3DS do débito não está nela (`GOV-22`).
6. **Com o débito ligado, a política de `/checkout` é observada, e não imposta** (`PAY-09`). É o modo
   somente-relatório do item 4: o navegador escreve no console cada origem que teria recusado.
   Continuam impostos `object-src 'none'`, `frame-ancestors 'none'` e `base-uri 'none'`, que o desafio
   não tem motivo para precisar. Isso não serve a clientes, e não chega a eles: o débito vem desligado,
   e a aplicação só sobe com o PagBank no endereço de testes. O que for observado decide a `GOV-22`.

O que a documentação oficial confirma e o que ela não diz (consulta de 2026-12-20; além das
páginas referenciadas, busca textual por `Content-Security-Policy`, `CSP`, `script-src`,
`frame-src` e `connect-src` nas 288 páginas listadas no índice do portal, sem nenhuma
ocorrência):

| Diretiva | Para quê | Origem confirmada pela documentação | O que a documentação não diz |
|---|---|---|---|
| `script-src` | Carregar o SDK | `https://assets.pagseguro.com.br` — script `https://assets.pagseguro.com.br/checkout-sdk-js/rc/dist/browser/pagseguro.min.js` ([R10], [R11]) | Versão fixa ou hash de integridade do script (o caminho contém `rc`); se o SDK carrega outros scripts. A página do 3DS afirma que o desafio exige "execução de js" de endereços que variam conforme a instituição financeira ([R11]), sem listá-los |
| `connect-src` | Chamadas feitas pelo SDK a partir do navegador | Nenhuma. A cifragem do cartão é local, sem chamada a servidor ([R10]) | Os hosts que `PagSeguro.setUp` e `PagSeguro.authenticate3DS` chamam. A página só indica que há chamadas a APIs do PagBank (o erro devolve `detail.httpStatus`, "retornado pelas APIs do PagBank") ([R11]) |
| `frame-src` | Quadros do desafio 3DS | Nenhuma | A página afirma que o desafio abre iframe para "diferentes endereços, cujos domínios variam conforme a instituição financeira" ([R11]). Não há lista publicada |
| `form-action` | Envio de formulário pelo fluxo 3DS, se houver | Nenhuma | Se o fluxo envia formulários e para onde |

Hosts que aparecem na documentação e **não entram** na política do navegador, porque são
chamados pelo backend: `sandbox.sdk.pagseguro.com` (criação da sessão 3DS; a página só lista o
servidor de sandbox, sem o de produção) ([R12]) e `sandbox.api.pagseguro.com` /
`api.pagseguro.com` (API de Pedidos) ([R1]).

**Conflito registrado, sem solução por suposição.** A orientação do provedor é: "não restrinja
o acesso a domínios específicos, pois durante a realização do desafio será necessário execução
de js e abertura de iframe para diferentes endereços, cujos domínios variam conforme a
instituição financeira" ([R11]). Ela colide com os itens 2 e 3 acima. A decisão do responsável
prevalece: o Nexus não libera curinga para acomodar o 3DS. Consequências:

- O crédito e o Pix não dependem do desafio 3DS; a política deles cabe no que está confirmado
  (`script-src` com a origem do SDK), a validar em sandbox.
- O **débito** depende do desafio. Se a observação em sandbox mostrar que as origens dos
  emissores não são enumeráveis, o débito não cabe na política decidida, e a saída (por exemplo,
  isolar o desafio em um documento separado com política própria, usar o checkout hospedado
  pelo provedor como contingência ou rever a política só para esse passo) é **nova decisão do
  responsável**, com as evidências do sandbox. Nenhuma delas está escolhida.
- No sandbox, os casos de 3DS são definidos por pares de número de cartão e valor ([R11]), não
  por emissores reais. **Inferência:** as origens observadas nele podem não representar as de
  produção; essa limitação acompanha qualquer lista que saia da homologação.

### 12. Regras financeiras do P0 (decididas em 2026-12-27, `GOV-38` e `GOV-39`)

O que as decisões do responsável mudam ou completam neste desenho. O dinheiro recebido e o estado da
cobrança são **dois fatos separados**: o estado diz o que o Nexus concluiu sobre a cobrança; a
divergência financeira registra o dinheiro que chegou e não coube nesse estado. Um nunca apaga o
outro.

| Situação | Regra | Onde entra |
|---|---|---|
| Preço, período e limite | PRO por 4990 centavos (`BRL`), 30 dias, 50 projetos ativos, pagamento único, sem renovação automática. Vêm do catálogo do backend | `PAY-01` |
| Validade do Pix | 30 minutos, definidos pelo backend. A documentação não publica mínimo nem máximo: a proposta não é contradita, e a prova é em sandbox | `PAY-03`, `PAY-07` |
| Início do período | Na confirmação válida do pagamento | `PAY-04` |
| Contratação com PRO vigente | Recusada antes de qualquer chamada ao provedor. O período é lido **depois** de gravar o pagamento novo, na mesma transação, porque a gravação pode ter esperado uma confirmação; havendo período, tudo é desfeito | `PAY-03` |
| **Pagamento tardio:** o provedor mostra como paga uma cobrança que aqui está `EXPIRED`, `CANCELED` ou `DECLINED` | O estado não regride e nenhum período é criado. A confirmação financeira fica registrada como divergência, com auditoria, alerta e [tratamento pelo operador](../operations/runbooks/payment-treatment.md) | `PAY-01` (domínio), `PAY-04`, `PAY-06` |
| **Segunda cobrança do mesmo pagamento:** a criação foi repetida e o provedor fez duas cobranças | A que o pagamento acompanha segue o curso normal. O dinheiro da outra é registrado como divergência, em qualquer estado, e encaminhado para devolução. Depende da idempotência ainda não provada (seção 3) | `PAY-01` (domínio), `PAY-04` |
| **Valor ou moeda diferentes** dos cobrados | Nunca confirma. Divergência registrada uma única vez, com o primeiro motivo | `PAY-01` (domínio), `PAY-04`, `PAY-06` |
| **Pagamento duplicado:** uma segunda cobrança é paga quando já existe período PRO vigente | Nenhum segundo período. Registro da divergência e encaminhamento ao procedimento de devolução | `PAY-04`, `PAY-06` |
| **Organização suspensa** | O pagamento válido é confirmado e o período contratado é ativado; o bloqueio da organização continua (`GOV-15`) | `PAY-04` |
| **Estorno e chargeback** | Procedimento operacional auditado, sem movimentar dinheiro real e sem automação no P0 | Runbook, `PAY-06` |
| Reconciliação | Agendador mínimo dentro da aplicação, protegido contra execução concorrente no banco, sem RabbitMQ (`GOV-40`) | `PAY-06` |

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
- Negativa revelada pela validação documental: sem consulta por referência própria no
  provedor, um resultado desconhecido na criação pode terminar em intervenção manual, e o
  tenant fica impedido de abrir nova cobrança até a resolução. O risco é aceito no P0 porque a
  alternativa (criar outra cobrança) pode cobrar duas vezes.
- Não automatizado no P0: estorno e chargeback. O tratamento é um procedimento operacional
  auditado (`GOV-39`); o comportamento-alvo está no ADR-012.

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
| Aceitar número de cartão ou CVV em claro no backend | O Nexus passa a tratar dados de cartão, fora do escopo assumido | Contrato da API sem esses campos; teste que rejeita requisição que os contenha |
| Validar a notificação depois de fazer parse ou reserializar o corpo | Assinatura deixa de conferir ou passa a ser contornável | Teste de autenticidade sobre o corpo bruto, com corpo alterado e com assinatura ausente |
| Persistir ou registrar dado do pagador (documento, telefone, endereço, e-mail) ou o payload bruto do provedor | Dado pessoal guardado sem finalidade; exposição em log, auditoria ou backup (`GOV-19`) | Teste de redação de logs com os campos do pagador; teste que compara as colunas das tabelas de pagamento com uma lista fechada (`PaymentStoreIntegrationTest`, `PAY-02`); revisão |
| Coletar campo do pagador que o contrato do provedor não exige para o meio escolhido | Coleta além do necessário (`GOV-19`) | Contrato da API de checkout por meio de pagamento; teste que rejeita campo não previsto |
| Ampliar a política de conteúdo do checkout com `*`, esquema isolado, `'unsafe-inline'` ou `'unsafe-eval'`, ou aplicá-la a outras rotas | Script de terceiro ou injetado ganha alcance sobre a página que recebe dados de cartão; a exceção vaza para o resto da aplicação (`GOV-20`) | Teste que lê o header da rota de checkout e das demais rotas e falha com fonte curinga, `unsafe-*` ou origem fora da lista aprovada |

## Validação documental do contrato PagBank

- **Data da consulta:** 2026-12-20.
- **Método:** leitura das páginas oficiais em `https://developer.pagbank.com.br`, a partir do
  índice publicado pelo próprio portal (`/llms.txt`). As 182 páginas dos guias de API e da
  referência foram baixadas em Markdown para busca textual; as 31 páginas listadas em
  "Referências" foram lidas (integralmente as curtas; por seção e por busca dirigida as longas,
  como "Objeto Order" e "Criar um pedido"). As referências apontam para a página pública
  correspondente.
- **Único host consultado:** `developer.pagbank.com.br`. Hosts citados pela documentação e
  **não acessados**: `sandbox.api.pagseguro.com` e `api.pagseguro.com` (APIs),
  `sandbox.sdk.pagseguro.com` (sessão 3DS), `assets.pagseguro.com.br` (SDK JavaScript),
  `portaldev.pagbank.com.br` (conta e token de sandbox), `ws.pagseguro.uol.com.br` (API legada
  de notificações).
- **O que não foi feito:** nenhuma conta ou credencial criada ou configurada; nenhuma chamada a
  API do PagBank; nenhum pedido, cobrança ou pagamento; nenhum script do provedor executado.
- **Alcance da evidência:** documentação descreve o contrato; não prova o comportamento do
  sandbox. Itens marcados como "provar em sandbox" permanecem abertos até a microtarefa de
  homologação, que depende de credenciais fornecidas pelo responsável pelo projeto.
- **Reconferência:** em 2026-12-29 as mesmas páginas foram baixadas de novo; o que mudou e o que
  faltava está em "Reconferência de 2026-12-29". Onde esta tabela e a reconferência divergirem,
  vale a reconferência.

Convenção: **Fato** = afirmado pela documentação, com referência. **Inferência** = conclusão de
desenho do Nexus. **Não localizado** = procurado nas páginas indicadas e ausente.

| Tema | O que a documentação oficial estabelece | Referência | Impacto no desenho | Limitação remanescente |
|---|---|---|---|---|
| API de Pedidos | Fato: `POST /orders` cria o pedido e, com `charges`, cria e paga na mesma chamada; `POST /orders/{order_id}/pay` paga um pedido já criado. Autenticação por header `Authorization: Bearer <token>`. Base de sandbox `https://sandbox.api.pagseguro.com`, produção `https://api.pagseguro.com`. `customer.tax_id` (CPF ou CNPJ) é obrigatório; valores em centavos inteiros; moeda somente `BRL`. Identificadores `ORDE_...` e `CHAR_...`; `reference_id` próprio de até 64 caracteres no pedido e na cobrança | [R1], [R2], [R5], [R7], [R8] | Fluxo de criar e pagar em uma chamada atende os três meios. `Money` em centavos confirmado. O checkout precisa coletar CPF ou CNPJ do pagador | Obrigatoriedade real de `name`, `email` e `items` não está marcada no esquema: provar em sandbox |
| Pix: QR Code e Copia e Cola | Fato: cobrança com `payment_method.type = PIX` e validade em `payment_method.pix.expiration_date`. A resposta traz `charges[].qr_code.id` e `charges[].qr_code.text` (Copia e Cola) e, em `charges[].links`, `QRCODE.PNG` (imagem) e `QRCODE.BASE64`. Estado inicial `WAITING` ou `DECLINED`; todo QR Code passa por análise de risco; uso único; um QR Code por pedido; a conta precisa de ao menos uma chave Pix ativa. Não pago até a validade: cancelado automaticamente, com notificação de cancelamento | [R6], [R9] | Validade definida pelo backend e exibida ao usuário. `EXPIRED` é derivado localmente. "Nova cobrança após expiração confirmada" exige consultar a cobrança e vê-la `CANCELED` | Validade padrão só está descrita para o formato anterior (`qr_codes`, até 23h59 do dia seguinte); o exemplo de payload na página de webhooks ainda usa esse formato. Cancelar no provedor um Pix não pago: não localizado |
| Cartão de crédito | Fato: `payment_method.type = CREDIT_CARD`, `installments` obrigatório, `capture: true` para cobrança em uma única operação, `card.encrypted` com o cartão cifrado, `holder.name` obrigatório com cifragem. Resultado em `charges[].status` e `charges[].payment_response` (`code` `20000` = sucesso; tabela de motivos de recusa) | [R7], [R10], [R23] | À vista: `installments = 1` e `capture = true`. Recusa tratada pelo código de resposta, sem expor a mensagem do emissor em log | Como provocar `IN_ANALYSIS` no sandbox: não localizado |
| Cartão de débito | Fato: "Cartão de Débito (Obrigatório 3DS)"; `payment_method.type = DEBIT_CARD` com `authentication_method` obrigatório | [R5], [R7], [R11] | Débito sempre passa pelo 3DS do provedor antes da criação do pedido | Não há exemplo oficial de pedido de débito com `card.encrypted` combinado ao 3DS interno (o exemplo usa crédito com número em claro). A combinação é inferência a partir do esquema: provar em sandbox. Habilitação de débito por conta: não localizado |
| Autenticação 3DS | Fato: o backend cria uma sessão (`POST https://sandbox.sdk.pagseguro.com/checkout-sdk/sessions`, `Bearer`, validade de 30 minutos). No navegador: `PagSeguro.setUp({session, env})` e `PagSeguro.authenticate3DS(request)`, com dados do comprador (nome, e-mail, telefone `MOBILE`), cartão (`id`, `encrypted` ou dados em claro), valor mínimo de 100 centavos em `BRL` e endereço de cobrança ou de entrega. Resultado: `AUTH_FLOW_COMPLETED` (com `AUTHENTICATED` ou `NOT_AUTHENTICATED` e um `id`), `AUTH_NOT_SUPPORTED` (no débito, encerrar), `CHANGE_PAYMENT_METHOD` (oferecer outro meio), `REQUIRE_CHALLENGE` (intermediário). A decisão de autenticar é do emissor | [R11], [R12] | O débito exige coletar telefone e endereço de cobrança. `AUTH_NOT_SUPPORTED` e `CHANGE_PAYMENT_METHOD` levam à troca de meio de pagamento, sem criar cobrança. Sessão expirada: criar outra e repetir | Casos de teste são definidos por número de cartão e valor específicos; não há cenário documentado para `AUTH_NOT_SUPPORTED` nem `CHANGE_PAYMENT_METHOD` |
| SDK de proteção dos dados do cartão | Fato: script `pagseguro.min.js` servido de `assets.pagseguro.com.br`; `PagSeguro.encryptCard({publicKey, holder, number, expMonth, expYear, securityCode})` devolve `encryptedCard`, `hasErrors` e `errors`; cifragem RSA local. Chave pública criada por `POST /public-keys` com `type: card`; no sandbox a chave é a mesma para todas as contas; troca só após 7 dias, com a anterior válida por mais 7. Cartão cifrado: uso único, 48 horas, somente na conta dona da chave | [R3], [R4], [R6], [R10], [R30] | O backend entrega a chave pública ao frontend por endpoint próprio; nada de cartão trafega em claro pelo Nexus. Nova tentativa exige cifrar de novo | Versão fixa ou verificação de integridade do script: não localizado (o caminho publicado contém `rc`). Risco de cadeia de suprimentos a tratar na estratégia de segurança |
| Idempotência | Fato: o guia geral afirma que a chave de idempotência vai em um header e que repetir a requisição com a mesma chave devolve a mesma resposta. O header `x-idempotency-key` (até 200 caracteres alfanuméricos, eficácia garantida por 48 horas) está declarado nas referências de Pagamentos Recorrentes. A lista de erros da API de Pedidos inclui `40005 idempotency_key_in_use` (`409`) | [R3], [R21], [R22], [R31] | A chave do provedor deriva do identificador do pagamento, persistido antes da chamada; o tratamento de `409` faz parte da recuperação | **Parcial:** a referência de `POST /orders` não declara o header, e as descrições divergem (mesma resposta versus `409` ou requisição não processada). Provar em sandbox |
| Webhooks | Fato: `notification_urls` no pedido (aceita uma URL; HTTPS recomendado); o PagBank envia `POST` a cada mudança de estado, com o mesmo payload da resposta síncrona; headers `x-product-origin` (`ORDER` ou `CHECKOUT`) e `x-product-id`. Eventos pós-transacionais chegam na mesma URL em formato de formulário (`notificationCode`, `notificationType`) e exigem consulta a uma API legada em XML. A API de Notificação (preferências) oferece os eventos `ORDER.CHARGE`, `CHARGEBACK`, `CANCELLATION` e `ENROLLMENT` | [R17], [R20] | O payload identifica pedido, `reference_id` e cobrança, o que basta para disparar a consulta. O endpoint tolera corpo não JSON | Política de reenvio, código de resposta esperado e prazo: não localizados. A API legada recebe o token na query string: não usar no P0 |
| Autenticidade das notificações | Fato: dois mecanismos. Anterior: header `x-authenticity-token` = hexadecimal de `SHA-256("{token}-{payload}")`, com o corpo sem reformatação. Novo: header `x-payload-signature` com uma ou mais assinaturas `SHA256withECDSA` em Base64 sobre o corpo bruto, validadas com a chave pública `type=webhook`; basta uma válida; rotação possível após 7 dias | [R17], [R18], [R19] | Validação sobre o corpo bruto, comparação em tempo constante, um mecanismo em vigor por instalação e rejeição sem a prova dele. Nenhum HMAC | Qual mecanismo acompanha notificações de `notification_urls` no sandbox: provar em sandbox. A página do modelo novo contém nota editorial pedindo confirmação da URL de produção do endpoint de chaves, e o caminho difere entre páginas (`/public-keys?type=webhook` e `/public-keys/{type}`) |
| Consulta de cobranças | Fato: `GET /orders/{order_id}`, `GET /orders?charge_id={charge_id}` e `GET /charges/{charge_id}`, com `Bearer`. Recursos consultáveis por até 36 meses; depois, `404` | [R13], [R14], [R15], [R28] | A confirmação consulta o pedido ou a cobrança pelo identificador do provedor, persistido na segunda transação | Consulta por `reference_id`: não localizada |
| Estados financeiros | Fato: `charges[].status` assume `AUTHORIZED`, `PAID`, `IN_ANALYSIS`, `DECLINED`, `CANCELED` e `WAITING`. A página do objeto não descreve estado no nível do pedido. Devolução parcial não altera o estado; a devolução total leva a `CANCELED` | [R6], [R8], [R17] | Tabela de correspondência na seção 4 | Não há estado de expiração nem de estorno; ambos são derivados (expiração: seção 4; estorno: ADR-012) |
| Limitações do sandbox | Fato: todas as contas novas nascem no sandbox; token obtido no Portal do Desenvolvedor. Simulador de Pix decide o cenário **pelo valor**: até R$ 100,00 pago na hora; de R$ 100,01 a R$ 200,00 pago após 5 minutos; de R$ 200,01 a R$ 300,00 aguardando; de R$ 300,01 a R$ 400,00 recusado; acima de R$ 400,00 aguardando. Dez cartões de teste (um aprovado e um negado para cada uma de cinco bandeiras, entre elas Visa, Mastercard, Elo e Hiper) valem em `/orders` e no pagamento de pedido; não há cartão de teste específico de débito nessa página. Casos de 3DS dependem de pares cartão e valor. Produção exige homologação obrigatória, com envio de requisições e respostas e prazo de até 4 dias úteis | [R24], [R25], [R26], [R27], [R29], [R11] | Com o preço proposto do PRO (R$ 49,90) o Pix de sandbox é sempre pago na hora. Cobrir pendente, recusado e os casos de 3DS exige **valores de teste diferentes do preço do catálogo**, por configuração explícita restrita ao perfil de homologação e registrada na evidência | Expiração de Pix e pagamento tardio: sem simulação documentada. Reenvio de notificações é citado, mas sem descrição do procedimento. Limites de requisições (`429`) dependem do perfil da conta e não são publicados |
| Recuperação após timeout | Fato: o guia recomenda reenviar a requisição com a mesma chave de idempotência quando não houver resposta conclusiva | [R3] | Fluxo de recuperação descrito na seção 3 | Sem consulta por `reference_id` e sem prova do header em `/orders`, um resultado desconhecido pode exigir intervenção manual. Provar em sandbox |

### Situação dos itens antes não verificados

| # | Item | Situação | Referência |
|---|---|---|---|
| 1 | URLs base de sandbox e produção; endpoints de criação e consulta de pedido e de cobrança | Verificado | [R1], [R7], [R13], [R14], [R15] |
| 2 | Forma de autenticação das requisições | Verificado (`Authorization: Bearer <token>`) | [R2], [R7] |
| 3 | Contrato do Pix (campos, validade, QR Code e Copia e Cola) | Verificado; validade padrão do formato atual não localizada | [R9] |
| 4 | Mecanismo de proteção de dados de cartão no navegador | Verificado | [R10], [R4] |
| 5 | Fluxo de 3DS para débito | Parcialmente verificado: obrigatoriedade e chamadas do SDK confirmadas; combinação de cartão cifrado com 3DS interno no débito é inferência | [R5], [R11], [R12] |
| 6 | Estados oficiais de cobrança e correspondência com os internos | Verificado | [R8], [R17] |
| 7 | Autenticidade das notificações e política de reenvio | Parcialmente verificado: dois mecanismos documentados; mecanismo efetivo no sandbox e política de reenvio em aberto | [R17], [R18], [R19] |
| 8 | Idempotência nativa na API | Parcialmente verificado: existe e tem código de erro na API de Pedidos; header não declarado em `POST /orders` | [R3], [R22], [R31] |
| 9 | Cartões de teste, simulação de Pix pago e limitações do sandbox | Verificado quanto ao que está publicado; cenários de expiração e análise sem simulação documentada | [R25], [R26] |
| 10 | Cancelamento, estorno e notificação de disputas | Parcialmente verificado: `POST /charges/{charge_id}/cancel` devolve valor total ou parcial (prazos: crédito e débito 350 dias, débito Mastercard 180, Pix 90); disputas chegam por evento pós-transacional ou pela API de Notificação. Fora do P0 (ADR-012) | [R6], [R16], [R17], [R20] |
| 11 | Requisitos de homologação para produção | Verificado; fora do escopo deste projeto (nenhuma operação em produção) | [R27], [R29] |

### Reconferência de 2026-12-29

Feita antes de escrever código de pagamento, porque o contrato é de terceiro e muda sem aviso. As 278
páginas em Markdown listadas no índice do portal foram baixadas (todas com HTTP 200) e cada uma traz
a data da última alteração. As 31 referências abaixo continuam publicadas; **só duas mudaram depois
de 2026-12-20**: "Criar um pedido" ([R7]) e "Objeto Order" ([R8]), ambas em 2026-12-21. As duas foram
relidas, e as páginas que sustentam o desenho (Pix, cartão, 3DS, idempotência, notificações e sua
autenticidade, consultas, cancelamento, erros e simulador) foram comparadas com o que este ADR afirma.
Continua sem nenhuma chamada à API e sem credencial.

**O que continua igual e sustenta o desenho:** as consultas existem só por identificador do provedor
(`GET /orders/{order_id}`, `GET /orders?charge_id=`, `GET /charges/{charge_id}`), sem consulta por
`reference_id`; os seis estados de `charges[].status`; `BRL` e centavos inteiros; `reference_id` de até
64 caracteres; Pix não pago cancelado automaticamente, com notificação; débito com 3DS obrigatório;
sessão 3DS de 30 minutos.

**O que faltava ou diverge entre as próprias páginas do provedor:**

| # | Achado | Referência | Consequência para o Nexus |
|---|---|---|---|
| 1 | O esquema de `POST /orders` **não declara** `pix.expiration_date`; o guia do Pix e o exemplo oficial da mesma página o usam. "Objeto Order" ainda diz que o objeto `pix` só é criado no pagamento | [R7], [R8], [R9] | A validade é enviada como no guia do Pix, e o que vale é a data devolvida na resposta, e não a pedida. Provar em sandbox |
| 2 | Não há validade mínima nem máxima publicada para o Pix | [R7], [R9] | Os 30 minutos aprovados (`GOV-38`) não são contraditos nem garantidos. Provar em sandbox |
| 3 | O limite de requisições aparece com dois status: `40004 rate_limit` com **HTTP 400** na tabela de erros da API de Pedidos e `429` no guia geral | [R21], [R22] | O adapter classifica o erro pelo **código**, e não só pelo status HTTP. Um `400` por limite não é recusa da cobrança |
| 4 | O corpo de erro tem dois formatos: `error` e `description` no pedido, `code` e `description` na cobrança | [R22] | O adapter lê os dois. Corpo irreconhecível vira resultado desconhecido, nunca recusa |
| 5 | `40010 pix_key_not_found` (HTTP 400) quando a conta não tem chave Pix ativa | [R22] | É erro de configuração do Nexus: a cobrança não foi criada, e quem precisa saber é a operação, não quem está comprando |
| 6 | O esquema marca como obrigatórios `card.exp_month`, `card.exp_year` e `authentication_method.eci`; os exemplos com cartão cifrado e com 3DS do PagBank não os enviam | [R7], [R10], [R11] | Seguir os exemplos do fluxo adotado. Provar em sandbox antes de concluir o crédito e o débito |
| 7 | As imagens do QR Code são endereços no host da API do provedor | [R9] | A página de checkout desenha o QR Code a partir de `qr_code.text`, sem carregar imagem externa. A política de conteúdo não precisa de exceção em `img-src` (seção 11) |
| 8 | O exemplo de notificação da página de webhooks ainda traz `qr_code` como lista no topo do pedido; o guia do Pix mostra a notificação paga com `charges[].qr_code` | [R9], [R17] | A notificação só fornece identificadores para a consulta. Nada mais é lido dela, então o formato antigo não quebra o fluxo |
| 9 | Datas aparecem com `Z` e com deslocamento `-03:00` | [R8], [R9] | Ler como instante com deslocamento, nunca como hora local |
| 10 | A idempotência continua descrita de formas diferentes: "mesma resposta" no guia de chaves, "já está em uso" no guia de status. `x-idempotency-key` só é declarado em pagamentos recorrentes | [R3], [R21], [R31] | Mantida a recuperação da seção 3. Provar em sandbox |
| 11 | A chave pública de notificações aparece em dois caminhos (`/public-keys?type=webhook` e `/public-keys/{type}`), e precisa ser criada antes da primeira notificação no modelo novo | [R19], [R20], [R30] | Caminho em configuração. Criar a chave é um passo da preparação do sandbox (`EXT-03`) |

O que foi procurado e **continua não localizado:** consulta por referência interna; cancelamento de
um Pix ainda não pago (no guia do Pix, o link `CHARGE.CANCEL` só aparece na cobrança paga); política de
reenvio de notificações e resposta esperada; simulação de expiração do Pix; qualquer menção a política
de conteúdo do navegador.

### Requisitos novos revelados pela documentação

São entradas para o PRD, a estratégia de segurança e o plano de entrega. Os itens 1 e 2
(`GOV-19`) e o item 3 (`GOV-20`) foram **decididos pelo responsável pelo projeto em
2026-12-20**; os itens 4 a 6 continuam a decidir:

1. **Documento do pagador:** CPF ou CNPJ é obrigatório em todo pedido. **Decidido (`GOV-19`):**
   o checkout o coleta, repassa ao provedor e não o persiste (seção 10).
2. **Dados adicionais no débito:** nome, e-mail, telefone celular e endereço de cobrança,
   exigidos pela autenticação 3DS. **Decidido (`GOV-19`):** coletados somente no débito,
   entregues ao SDK e não persistidos (seção 10).
3. **Política de conteúdo do checkout:** origem do SDK, host de sessão e domínios variáveis dos
   emissores no desafio 3DS. **Decidido (`GOV-20`):** política dedicada e mínima só na rota de
   checkout, sem curinga nem `unsafe-*`; lista de origens validada em sandbox (seção 11).
4. **Valores de teste por cenário** na homologação em sandbox, sem tocar no preço do catálogo
   usado fora desse perfil.
5. **Liberação de rede** para os hosts de sandbox apenas no momento da homologação.
6. **Prazo de homologação do provedor** (até 4 dias úteis) caso produção venha a ser
   considerada; hoje está fora do escopo.

### Condições para considerar a integração homologada

A validação documental **não** homologa a integração. Continuam pendentes, na microtarefa de
homologação em sandbox:

- conta e token de sandbox fornecidos pelo responsável pelo projeto, por variável de ambiente
  (nunca no repositório), e chave Pix cadastrada na conta;
- prova do header de idempotência e do comportamento de repetição em `POST /orders`;
- prova do mecanismo de autenticidade que acompanha as notificações e da política de reenvio;
- prova do pedido de débito com cartão cifrado e 3DS interno;
- prova de quais campos de `customer` a criação do pedido realmente exige, por meio de
  pagamento (seção 10);
- observação, com a política de conteúdo em modo somente-relatório, das origens que o SDK e o
  desafio 3DS usam em `script-src`, `connect-src`, `frame-src` e `form-action` (seção 11);
- execução dos três meios de pagamento e dos cenários de pendência, recusa e expiração que o
  sandbox permitir, com evidências sem dados sensíveis;
- URL pública temporária para receber notificações, ou registro de que a confirmação foi
  exercida apenas por consulta.

Enquanto isso, o adapter `SimulatedPaymentGateway` sustenta o desenvolvimento e os testes
locais, e seus stubs só podem usar campos listados como Fato nesta seção.

## Referências

Todas consultadas em 2026-12-20 e de novo em 2026-12-29, no host `developer.pagbank.com.br`.

- [R1] Ambientes disponíveis: https://developer.pagbank.com.br/docs/ambientes-disponiveis
- [R2] Token de autenticação: https://developer.pagbank.com.br/docs/token-de-autenticacao
- [R3] Chaves públicas e de idempotência:
  https://developer.pagbank.com.br/docs/chaves-publicas-e-de-idempotencia
- [R4] Chaves públicas: https://developer.pagbank.com.br/docs/chaves-publicas
- [R5] Pedidos e pagamentos (Order):
  https://developer.pagbank.com.br/docs/pedidos-e-pagamentos-order
- [R6] Serviços de pedidos e pagamentos:
  https://developer.pagbank.com.br/docs/servicos-de-pedidos-e-pagamentos
- [R7] Criar um pedido: https://developer.pagbank.com.br/reference/criar-pedido
- [R8] Objeto Order: https://developer.pagbank.com.br/reference/objeto-order
- [R9] Criar pedido com QR Code PIX:
  https://developer.pagbank.com.br/reference/criar-pedido-com-qr-code-pix-v2
- [R10] Criar e pagar um pedido com cartão:
  https://developer.pagbank.com.br/reference/criar-pagar-pedido-com-cartao
- [R11] Criar e pagar com autenticação 3DS do PagBank:
  https://developer.pagbank.com.br/reference/criar-pagar-pedido-com-3ds-validacao-pagbank
- [R12] Criar sessão de autenticação 3DS:
  https://developer.pagbank.com.br/reference/criar-sessao-autenticacao-3ds
- [R13] Consultar pedido: https://developer.pagbank.com.br/reference/consultar-pedido
- [R14] Consultar pedido através de parâmetros:
  https://developer.pagbank.com.br/reference/consultar-pedido-parametros
- [R15] Consultar pagamento: https://developer.pagbank.com.br/reference/consultar-pagamento
- [R16] Cancelar pagamento: https://developer.pagbank.com.br/reference/cancelar-pagamento
- [R17] Webhooks: https://developer.pagbank.com.br/reference/webhooks
- [R18] Confirmar autenticidade da notificação (modelo anterior):
  https://developer.pagbank.com.br/reference/confirmar-autenticidade-da-notificacao
- [R19] Validação de autenticidade (modelo novo):
  https://developer.pagbank.com.br/reference/validacao-de-autenticidade
- [R20] Criar Preferência de Notificação:
  https://developer.pagbank.com.br/reference/criar-preferencia
- [R21] Códigos de status: https://developer.pagbank.com.br/docs/codigos-de-status
- [R22] Códigos de erro da API de Pedidos:
  https://developer.pagbank.com.br/reference/codigos-de-erro-order
- [R23] Motivos de compra negada:
  https://developer.pagbank.com.br/reference/motivos-de-compra-negada
- [R24] Testar integração: https://developer.pagbank.com.br/docs/testar-integracao
- [R25] Cartões de teste: https://developer.pagbank.com.br/docs/cartoes-de-teste
- [R26] Simulador: https://developer.pagbank.com.br/docs/simulador
- [R27] Solicitar homologação: https://developer.pagbank.com.br/docs/solicitar-homologacao
- [R28] Primeiros passos: https://developer.pagbank.com.br/docs/primeiros-passos
- [R29] Crie sua conta PagBank: https://developer.pagbank.com.br/docs/crie-sua-conta-pagbank
- [R30] Criar chave pública: https://developer.pagbank.com.br/reference/criar-chave-publica
- [R31] Retentativa de cobrança manual (descrição de `x-idempotency-key`):
  https://developer.pagbank.com.br/reference/retentativa-de-cobranca-manual
- Índice das páginas: https://developer.pagbank.com.br/llms.txt
- Cielo — API E-commerce (alternativa arquitetural, **não consultada**):
  https://docs.cielo.com.br/atendimento/docs/o-que-%C3%A9-a-api-e-commerce-cielo
