# Conta de testes do PagBank (`EXT-03` e `EXT-04`)

> **Summary (EN):** How the project owner gets a PagBank sandbox account, checks it, stores its token outside the
> repository and gives the environment what the payment homologation needs. Based on the official documentation; no
> step was executed from this project yet, because the account belongs to the owner.

O que fazer para que o Nexus SaaS converse com o ambiente de testes do PagBank. O sandbox **não move dinheiro**. Os passos vêm da
documentação oficial, conferida em 2026-12-30. **Nenhum foi executado por este projeto**, porque a conta é do responsável.

> **Nunca envie o token por conversa, commit, issue, captura de tela ou log.** Ele permite criar cobranças em nome da conta. Se
> vazar, gere outro.

## 1. O que o responsável precisa fazer

| Passo | Onde | Resultado esperado |
|---|---|---|
| 1. Criar a conta | [Portal do Desenvolvedor](https://portaldev.pagbank.com.br/) | Conta de sandbox. Toda conta nova nasce nele, e produção exige homologação ([fonte][conta]) |
| 2. Copiar o token | No portal, aba **Tokens** ([fonte][token]) | Um token de sandbox, guardado em um gerenciador de senhas |
| 3. Conferir a chave Pix | Na conta | Pelo menos uma chave Pix ativa. Sem ela o QR Code não é gerado: erro `pix_key_not_found` ([fonte][pix]) |
| 4. Conferir o token | No terminal, seção 2 | Qualquer resposta que não seja `401` nem `403` |
| 5. Criar a chave dos cartões | No terminal, seção 2.1 | `200` na conferência. Sem ela, o cartão não é oferecido, e o Pix continua |
| 6. Entregar o token ao ambiente | Seção 3 | A variável existe, e o valor não aparece em lugar nenhum |
| 7. Liberar a rede | Seção 4 | O ambiente alcança os três endereços |

**Não é preciso** gerar certificado digital (mTLS) nem passar pelo *Connect challenge*: a documentação os reserva às APIs de
Transferência e Pix Bacen. A API Connect serve para agir em nome de outras contas, e o Nexus vende em nome próprio.

**A documentação não diz como habilitar cada meio de pagamento no sandbox**, nem se é preciso. Só a primeira cobrança de cada meio
responde, e é uma das provas do `PAY-11`. Se um meio for recusado, o caminho é o suporte do PagBank.

## 2. Conferir o token

A chamada só lê a chave pública da conta: não cria cobrança. O token é digitado sem aparecer na tela e não fica no histórico.

```bash
read -rsp 'Token do sandbox: ' NEXUS_PAGBANK_TOKEN
```

```bash
printf 'Authorization: Bearer %s' "$NEXUS_PAGBANK_TOKEN" |
  curl --silent --show-error --output /dev/null --write-out '%{http_code}\n' \
    --header @- https://sandbox.api.pagseguro.com/public-keys/card
```

| Resposta | O que quer dizer | O que fazer |
|---|---|---|
| `200` | O token vale, e a chave dos cartões já existe | Seguir para a seção 3 |
| `401` ou `403` | O token não foi aceito | Copiá-lo de novo e conferir se é o do sandbox, e não o de produção |
| Outro número entre `400` e `499` | O mais provável é a chave dos cartões ainda não existir: a documentação só cita `400`, sem dizer a causa | Seção 2.1 |

### 2.1 Criar a chave dos cartões

O navegador cifra o cartão com uma chave pública da conta, que precisa ser criada uma vez ([fonte][chave]). A aplicação só a lê: criar é
uma mudança na conta, e por isso fica com o responsável. Com o token ainda na variável:

```bash
printf 'Authorization: Bearer %s' "$NEXUS_PAGBANK_TOKEN" |
  curl --silent --show-error --output /dev/null --write-out '%{http_code}\n' \
    --header @- --header 'Content-Type: application/json' \
    --data '{"type": "card"}' https://sandbox.api.pagseguro.com/public-keys
```

`201` é a chave criada. Repita a conferência acima, que agora responde `200`, e apague o token do terminal:

```bash
unset NEXUS_PAGBANK_TOKEN
```

A chave é pública e não expira; no sandbox, é a mesma para todas as contas. Se for trocada, a anterior vale por mais sete dias, e a
aplicação passa a usar a nova em até uma hora.

## 3. Entregar o token ao ambiente

| Onde roda | Como |
|---|---|
| Computador próprio | No `.env` da raiz, que o Git ignora: `NEXUS_PAGBANK_TOKEN=` seguido do valor |
| Sessão do Claude Code na nuvem | Nas configurações do ambiente, como variável `NEXUS_PAGBANK_TOKEN`. Vale para sessões novas. Quem usa o ambiente consegue ler a variável, então ele deve ser pessoal, e o token só o do sandbox |

Configurar o token **não liga nada sozinho**: o provedor continua simulado, e as notificações continuam recusadas enquanto
`NEXUS_PAGBANK_NOTIFICATION_PROOF` for `none`.

| Variável | Para quê | Valor |
|---|---|---|
| `NEXUS_PAGBANK_TOKEN` | Chamar a API e conferir notificações com `x-authenticity-token` | O token do passo 2 |
| `NEXUS_PAGBANK_NOTIFICATION_PROOF` | Qual cabeçalho prova que a notificação é do PagBank | `x-authenticity-token`, `x-payload-signature` ou `none` (padrão) |
| `NEXUS_PAGBANK_WEBHOOK_PUBLIC_KEYS` | Chaves para `x-payload-signature` | Separadas por vírgula. Precisam ser criadas antes, e a documentação dá dois caminhos para lê-las ([ADR-007](../adr/ADR-007-payment-integration-strategy.md)) |
| `NEXUS_PAYMENTS_PROVIDER` | Passar a cobrar pelo sandbox do PagBank em vez do provedor simulado | `pagbank`. Cobra por Pix (`PAY-07`) e por cartão de crédito (`PAY-08`) |
| `NEXUS_PAGBANK_DEBIT_CARD` | Oferecer também o débito, para observar o desafio do 3DS (`PAY-09`) | `true`. Em branco ou `false` (padrão), o débito não aparece e responde `422 payment.method_unavailable` |
| `NEXUS_PAGBANK_NOTIFICATION_URL` | Pedir ao PagBank que avise das mudanças | O endereço da seção 5. Em branco (padrão), ele não avisa, e a reconciliação pergunta sozinha |

**A aplicação não sobe** com `NEXUS_PAYMENTS_PROVIDER=pagbank` se faltar o token ou ele tiver um caractere invisível, comum ao
copiar de um documento; se o endereço da API não for o do sandbox nem um de laboratório nesta máquina (o da produção é recusado);
ou se houver endereço de notificação sem um mecanismo que as prove. Ao subir, o log diz com qual servidor ela fala:
`Payments go to PagBank at …`.

**Antes de trocar o provedor simulado pelo PagBank**, o ambiente precisa estar sem pagamentos em aberto: cada pagamento guarda quem o
criou, e o PagBank nada sabe de uma cobrança simulada. Em um laboratório, basta recriar o volume.

## 4. Endereços a liberar

| Endereço | Quem chama | Para quê |
|---|---|---|
| `sandbox.api.pagseguro.com` | Servidor | Criar e consultar pedidos, chaves públicas |
| `sandbox.sdk.pagseguro.com` | Servidor | Abrir a sessão de autenticação 3DS do débito |
| `assets.pagseguro.com.br` | Navegador | O script que cifra os dados do cartão |

O desafio do 3DS abre páginas do banco emissor, e o PagBank pede para **não restringir** os domínios dele ([fonte][3ds]). Isso
contraria a política de conteúdo estrita do projeto, e a escolha é a decisão `GOV-22`, a tomar com o que o sandbox mostrar.

**Como observar o desafio:**

1. Suba a aplicação com `NEXUS_PAGBANK_DEBIT_CARD=true`. A política de `/checkout` passa a só relatar o que recusaria.
2. Abra a contratação com o console do navegador visível, escolha o débito e use um cartão de teste da seção 6.
3. Anote cada linha do console que traga `report-only Content Security Policy directive`: a diretiva e a origem. É a lista que
   falta. O texto é o do Chromium; outro navegador escreve o seu.
4. Repita com um cartão de cada bandeira da lista oficial, com e sem desafio, e compare. Se a lista mudar a cada banco, ela não
   serve de política, e a `GOV-22` precisa de outra saída.
5. Volte a variável para `false`.

Anote também se a janela do banco fica na tela quando o tempo de 30 minutos acaba.

## 5. Endereço para receber notificações (`EXT-04`)

O PagBank avisa de cada mudança com um `POST` ao endereço informado no próprio pedido, no campo `notification_urls`
([fonte][webhooks]). Não há nada a cadastrar no portal para isso. O endereço precisa ser público e com HTTPS:

```text
https://<endereço público>/webhooks/payments/pagbank
```

- Em um computador próprio, isso pede um túnel HTTPS temporário. **Exponha só esse caminho**, e só durante o teste: o túnel
  publica na internet tudo o que estiver atrás dele.
- Sem este endereço, Pix, crédito, débito e boleto ainda podem ser provados: a reconciliação pergunta ao provedor sozinha. Fica sem
  prova só a chegada da notificação.

## 6. Dados de teste

São os publicados pelo PagBank. **Nenhum cartão, CPF ou conta real.**

O resultado depende do **valor** da cobrança, e o PRO custa sempre R$ 49,90:

| Meio | Com R$ 49,90 | Outros resultados pedem |
|---|---|---|
| Pix ([fonte][simulador]) | Pago na hora | Pago em 5 minutos: de R$ 100,01 a R$ 200,00. Aguardando: de R$ 200,01 a R$ 300,00. Recusado: de R$ 300,01 a R$ 400,00 |
| Boleto ([fonte][simulador]) | Pago na hora | Pago em 5 minutos: de R$ 100,01 a R$ 200,00. Cancelado por expiração em 5 minutos: de R$ 200,01 a R$ 300,00; na hora: de R$ 300,01 a R$ 400,00 |
| Crédito ([fonte][cartoes]) | Depende do cartão de teste | Outro cartão da lista oficial: um aprovado e um negado para cada bandeira |
| Débito com 3DS ([fonte][3ds]) | **Não documentado** | Cada caso é um par de cartão e valor. Por exemplo, um valor de R$ 27,01 para o Visa autenticado sem desafio |

**Consequência para a homologação.** Pela tela, com o preço real, só o caminho feliz do Pix e do boleto acontece. Recusa, espera,
expiração e os casos do 3DS são provados por uma suíte à parte, que chama o adaptador com os valores da documentação. O preço do
plano não muda para acomodar o teste, e essa suíte nunca roda no pipeline normal.

## 7. Homologação pelo PagBank

É obrigatória **só para usar a produção**, que não está autorizada neste projeto. Pede as requisições e as respostas do sandbox em
um formulário, com prazo de até 4 dias úteis ([fonte][homologacao]). Os registros são enviados sem token e sem dados pessoais.

## 8. Quando terminar

Basta avisar que a conta existe, o token está configurado e a rede está liberada, **sem enviar valor nenhum**. Com isso começam as
provas do `PAY-07` (Pix) e, em seguida, crédito, débito e boleto, com o resultado registrado no `PAY-11`.

[conta]: https://developer.pagbank.com.br/docs/crie-sua-conta-pagbank
[token]: https://developer.pagbank.com.br/docs/token-de-autenticacao
[chave]: https://developer.pagbank.com.br/reference/criar-chave-publica
[pix]: https://developer.pagbank.com.br/reference/criar-pedido-com-qr-code-pix-v2
[3ds]: https://developer.pagbank.com.br/reference/criar-pagar-pedido-com-3ds-validacao-pagbank
[webhooks]: https://developer.pagbank.com.br/reference/webhooks
[simulador]: https://developer.pagbank.com.br/docs/simulador
[cartoes]: https://developer.pagbank.com.br/docs/cartoes-de-teste
[homologacao]: https://developer.pagbank.com.br/docs/solicitar-homologacao
