# ADR-019 — Limitação de taxa na borda HTTP, por chamador, em memória da instância

- **Status:** Aceito em 2026-12-26 pelo responsável, **para a arquitetura atual de uma instância**.
  **Revisão obrigatória antes de escalar horizontalmente**: com mais de uma instância, os
  contadores em memória deixam de impor os limites configurados.
- **Data:** 2026-12-26
- **Capacidades afetadas:** Security (`SEC`), Tenant Isolation (`ISO`), Identity and Access
  Management (`IAM`), Operations (`OBS`)
- **Prioridade:** P0

## Contexto

O Blueprint exige o `429` no contrato de erros, e o runbook de noisy neighbor depende de um limite
de requisições. As guidelines de segurança pedem limite em login e callback e em aceite de convite,
e no futuro em criação de pagamento e no webhook. Até aqui não existia limite nenhum: um único
chamador podia usar sem restrição as threads do Tomcat, o pool de 8 conexões e a verificação de
assinatura de tokens. Uma pessoa podia criar organizações sem limite, e cada início de login
criava uma sessão no servidor.

Restrições:

- o P0 roda **uma instância** da aplicação (ADR-011), numa máquina de 4 GB;
- o Redis é P1 e nunca é autoridade (ADR-009);
- o PostgreSQL é a fonte de verdade de autorização e quota, e um contador por requisição no banco
  somaria uma escrita a cada leitura;
- o tenant vem da rota e só é validado depois da autenticação.

## Decisão

1. **Token bucket por chave, em memória da instância.** Cada limite tem uma rajada (`burst`) e uma
   taxa sustentada (`requests` por `per`). O estado de cada chave são dois números, trocados com
   compare-and-set, sem lock e sem banco.
2. **Dois estágios, em todas as cadeias de segurança:**
   - antes da autenticação, **por endereço do cliente**: limita o custo que um endereço pode impor à
     própria autenticação (assinatura de tokens forjados, leitura de sessão). É generoso, porque
     várias pessoas podem compartilhar um endereço atrás de NAT;
   - depois da autenticação, **por tipo de chamador**: anônimo (por endereço), pessoa (issuer e
     subject do ID token da sessão) e service principal (issuer e subject do token). Os fluxos
     sensíveis têm limites próprios, mais estritos, cobrados antes do limite geral: início de login
     (por endereço), criação de organização, criação de convite e aceite de convite (por pessoa).
3. **A chave nunca é a organização.** Um limite por organização tirado da rota deixaria um estranho
   gastar o orçamento de outra organização com requisições que seriam recusadas de qualquer forma.
   Como a chave é a identidade, a pessoa ou o service principal de uma organização não desacelera
   outra.
4. **O endereço é o par TCP** informado pelo container. Nenhum `X-Forwarded-For` é lido. Atrás de um
   proxy, a implantação habilita o suporte do container a cabeçalhos encaminhados, com o endereço do
   proxy como confiável.
5. **Resposta:** `429 request.rate_limited` (RFC 9457), com `Retry-After` em segundos inteiros
   arredondados para cima. A resposta não diz qual limite nem qual chave foi contada. A recusa passa
   pelo mesmo resolvedor de erros da aplicação e leva os mesmos headers de segurança.
6. **Memória limitada:** no máximo `max-tracked-keys` chaves por limite. Quando o mapa enche, são
   descartados os buckets cheios, que equivalem a um bucket inexistente, no máximo uma vez por
   segundo. Se o mapa continuar cheio, uma chave nova é recusada, em vez de despejar um chamador que
   está sendo limitado.
7. **Configuração obrigatória:** todos os limites são propriedades sem valor padrão no código. Falta
   de um limite faz a aplicação não subir. Os valores e a justificativa de cada um estão em
   `application.yaml` e em [limitação de taxa](../security/RATE_LIMITING.md).

## Alternativas consideradas

| Alternativa | Vantagens | Desvantagens | Motivo do descarte |
|---|---|---|---|
| Contador no PostgreSQL | Compartilhado entre instâncias; durável | Uma escrita por requisição, inclusive em leituras; contenção na linha do chamador; o limite passaria a consumir o recurso que deveria proteger | Desproporcional para uma instância; transforma a proteção em carga |
| Redis | Compartilhado entre instâncias; padrão de mercado | Componente novo no P0, que é P1 (ADR-009); mais um ponto de falha e memória na máquina de 4 GB | Fora da topologia aprovada do P0; é a evolução registrada para várias instâncias |
| Biblioteca (Bucket4j ou Resilience4j) | Algoritmos prontos e testados | Dependência nova para cerca de 100 linhas de lógica própria, testada; o algoritmo do projeto é simples e auditável | Dependências sem necessidade comprovada são proibidas (CLAUDE.md, seção 7) |
| Janela fixa por minuto | Implementação trivial | Permite o dobro do limite na virada da janela; não acomoda a rajada de uma página que carrega | Comportamento pior nos dois extremos |
| Limite só no proxy reverso | Nada na aplicação | Não conhece a identidade (pessoa, service principal), só o endereço; não existe proxy no ambiente do P0 | Não diferencia chamadores, que é o requisito |
| Limite por organização | Contém o "vizinho barulhento" no nível do tenant | Precisa do tenant antes de validá-lo; um estranho gastaria o orçamento da vítima | Abre um ataque de negação de serviço entre organizações |

## Consequências

- Positivas: o `429` existe e é testado; o custo de autenticação por endereço é limitado; tokens
  forjados em massa deixam de custar verificação de assinatura depois do orçamento; criação de
  organizações e enumeração de slugs ficam contidas; isolamento entre organizações preservado por
  construção (a chave é a identidade).
- Negativas e trade-offs aceitos:
  - **Os contadores são por instância e se perdem no reinício.** Com N instâncias, cada uma limita
    sozinha, e o limite efetivo vira N vezes o configurado. A evolução registrada é um armazenamento
    compartilhado (Redis, quando o P1 o trouxer, só como contador, nunca como autoridade).
  - Atrás de NAT, várias pessoas dividem o orçamento por endereço. Por isso esse orçamento é
    generoso e o limite de verdade é por identidade, depois da autenticação.
  - Uma corrida rara (um bucket descartado no instante em que é usado) concede no máximo uma
    requisição extra. Torná-la exata exigiria um lock por requisição.
  - Um reinício devolve a rajada inteira a todos os chamadores.
  - Atrás de um proxy sem configuração, todos dividem os limites por endereço.

## Invariantes e impacto de mudança

- A chave de pessoa e de service principal vem da credencial validada, nunca de algo que o cliente
  só declara. Trocar para o endereço junta pessoas diferentes num mesmo orçamento; trocar para a
  organização da rota abre o ataque descrito acima.
- Os fluxos sensíveis são cobrados antes do limite geral. Inverter a ordem faz uma recusa do fluxo
  sensível gastar o orçamento geral da pessoa.
- As duas instâncias do filtro na cadeia de integração precisam de marcadores distintos de "já
  filtrado". Com o marcador padrão, a segunda instância pularia a requisição sem cobrar nada.
- Testes que protegem a decisão: `TokenBucketTest` (aritmética, relógio que volta, 64 threads),
  `RateLimiterTest` (chaves independentes, recuperação, limite de memória), `RateLimitPolicyTest`
  (classificação, `X-Forwarded-For` ignorado, ordem dos fluxos sensíveis, rotas conferidas contra o
  contrato publicado) e `RateLimitHttpIntegrationTest` (sete cenários em HTTP real: anônimo com
  recuperação pelo `Retry-After`, isolamento entre organizações, service principals, tokens
  forjados, fluxo sensível, início de login sem sessão criada, 20 requisições simultâneas) e
  `ProductionRateLimitsIntegrationTest` (os valores do `application.yaml` empacotado: esgotamento,
  `Retry-After`, recuperação, concorrência e isolamento entre pessoas).
  Mutações reprovadas: marcador compartilhado, pessoa por endereço, orçamento geral primeiro.

## Itens não verificados

- Valores com uso real de clientes: a carga do `VAL-02` não teve recusas, mas é sintética. A métrica
  `nexus_rate_limit_refused_total` é a base da recalibração.
- Comportamento atrás de um proxy reverso: não existe proxy no ambiente do P0; a configuração está
  descrita, mas não exercitada.

## Referências

- RFC 6585, seção 4 (`429 Too Many Requests`); RFC 9110, seção 10.2.3 (`Retry-After`).
- [Limitação de taxa](../security/RATE_LIMITING.md); [catálogo de erros](../api/ERROR_CATALOG.md).
- ADR-009 (Redis nunca é autoridade), ADR-011 (topologia de implantação).
