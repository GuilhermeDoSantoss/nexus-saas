# Performance e memória: medições de laboratório (`VAL-02`, `FND-10`)

> **English summary.** The laboratory hypothesis of the Blueprint (50 requests per second for 10
> minutes with a read p95 at or below 200 ms) was measured twice with k6 against the Compose
> environment: read p95 of 3.8 ms and 3.5 ms on the client side, 3.0 ms and 2.8 ms on the server
> side, no failed request and no rate-limit refusal, with the application using about 2% of four
> vCPUs. The load surfaced one defect, outside the application: Tempo, in the observability
> profile, was being killed for memory in a loop; its configuration and limit were fixed and
> soaked. The memory of the 4 GB reference notebook (`FND-10`) was simulated with a kernel-enforced
> cgroup limit. All numbers describe this machine and this dataset; none is a production SLA.

**Medido em 2026-12-26.** Hipóteses do Blueprint tratadas como hipóteses: o resultado é o que foi
medido, com as condições abaixo, e não uma promessa de produção.

## 1. Hipótese e veredito

| Hipótese (`NFR-PERF-01`, `H13`) | Medido | Veredito |
|---|---|---|
| 50 req/s por 10 min | 50 iterações/s durante os 10 min de cada execução, ou 51,8 e 51,9 req/s no servidor (4% das iterações fazem uma leitura a mais). Nenhuma iteração descartada pelo k6. Contagem na seção 3.3 | Sustentado |
| p95 de leitura ≤ 200 ms | 3,8 ms e 3,5 ms (cliente), 3,0 ms e 2,8 ms (servidor), em duas execuções | Atendida com margem de ~50× |
| Taxa de erro irrelevante | 0 falhas (0,00%) em 64.897 requisições, somando as duas execuções e os aquecimentos; 0 respostas 5xx; 0 recusas por limite de taxa | Atendida |

**Leitura crítica:** a margem diz que 50 req/s está longe do limite desta máquina, não onde fica o
limite. A capacidade máxima não foi medida: ultrapassar 50 req/s com quatro pessoas esbarra nos
limites de taxa por pessoa e por endereço (`SEC-02`), que são parte do produto. Medir a saturação
exige uma execução com os limites elevados e rotulada como tal, que não fazia parte do critério.

## 2. Condições da medição

| Item | Valor |
|---|---|
| Máquina | 4 vCPU Intel Xeon (contêiner de nuvem), 16 GB de RAM, Docker 29.9.3. **Não** é o notebook de referência |
| Versão | `main` em `0c24a6f` (imagem `nexus-saas-app` construída desse commit) |
| Ambiente | Compose: conjunto core (aplicação 512 MiB, PostgreSQL 384 MiB, Keycloak 768 MiB) mais o profile `observability`, com exportação OTLP e **100% das requisições rastreadas**. É uma configuração pessimista: o padrão da aplicação é 10% |
| Pool de conexões | HikariCP com 8 conexões; `statement_timeout` de 8 s |
| Dataset | 4 pessoas sintéticas, cada uma com uma organização nova de 4 projetos com 25 tarefas (400 tarefas). A carga cria cerca de 1.800 tarefas por execução. Há também as organizações dos laboratórios anteriores |
| Gerador | k6 2.4.0 (`versions.lock`), na mesma máquina, taxa de chegada constante (carga aberta: um servidor lento não reduz a carga oferecida) |
| Aquecimento | 1 min a 20 req/s, fora das métricas (`phase:warmup`) |
| Duração | 10 min a 50 req/s |
| Mistura | 90% leituras: listar projetos 25%, ler projeto 20%, listar tarefas 20%, ler tarefa 15%, ler organização 10%. 10% escritas: criar tarefa 6% e alterar tarefa 4%, esta como leitura e depois `PATCH` com o `If-Match` lido |
| Identidades | 4 sessões do navegador, cada uma a 12,5 req/s, abaixo do limite por pessoa (20/s sustentado). Um `429` contaria como falha |
| Comando | `RATE=50 DURATION=10m scripts/performance/load-test.sh` |

## 3. Resultados

### 3.1 Latência pelo cliente (k6, fase medida, ms)

| Operação | Execução 1: mediana / p95 / p99 / máx | Execução 2: mediana / p95 / p99 / máx |
|---|---|---|
| **Leituras (todas)** | 2,70 / **3,84** / 5,27 / 131,1 | 2,52 / **3,53** / 5,26 / 13,9 |
| Listar projetos | 2,65 / 3,77 / 5,45 / 131,1 | 2,47 / 3,42 / 5,05 / 11,8 |
| Ler projeto | 2,59 / 3,58 / 4,53 / 11,5 | 2,42 / 3,39 / 4,88 / 9,1 |
| Listar tarefas | 2,96 / 4,15 / 5,86 / 11,8 | 2,75 / 3,80 / 5,89 / 10,4 |
| Ler tarefa | 2,72 / 3,76 / 5,03 / 10,7 | 2,56 / 3,55 / 4,75 / 13,9 |
| Ler organização | 2,55 / 3,59 / 5,32 / 10,2 | 2,36 / 3,31 / 5,28 / 12,0 |
| **Escritas (todas)** | 3,63 / 5,42 / 7,43 / 116,4 | 3,21 / 4,91 / 6,68 / 10,8 |
| Criar tarefa | 4,17 / 5,78 / 7,97 / 11,8 | 3,74 / 5,18 / 6,82 / 10,8 |
| Alterar tarefa (`PATCH`) | 3,61 / 5,07 / 7,53 / 12,7 | 3,18 / 4,50 / 7,04 / 9,6 |

Os máximos de 131 ms e 116 ms da execução 1 são eventos isolados (p99 de 5 ms). Coincidem com a
maior pausa de coleta de lixo registrada (122 ms) e não se repetiram na execução 2.

### 3.2 Servidor, pool e recursos

| Medida | Execução 1 | Execução 2 |
|---|---|---|
| p50 / p95 / p99 de `GET` no servidor (histograma do Micrometer) | 2,1 / 3,0 / 3,9 ms | 1,9 / 2,8 / 3,8 ms |
| p95 de escrita no servidor | 5,3 ms | 4,7 ms |
| Threads esperando conexão do pool, máximo | 0 | 0 |
| Aquisição de conexão mais lenta | 0,41 ms | 0,37 ms |
| Conexão segura por mais tempo | 11 ms | 7 ms |
| CPU do processo da aplicação, média (das 4 vCPU) | 2,3% | 1,8% |
| Memória da JVM em uso, máximo | 194 MiB | 206 MiB |
| Pico de memória do contêiner da aplicação (limite 512 MiB) | 321 MiB | 333 MiB |
| PostgreSQL: pico de memória / CPU média | 50 MiB / 6% de um núcleo | 51 MiB / 6% |
| Keycloak: pico de memória (limite 768 MiB) | 638 MiB | 637 MiB |

O Keycloak não participa da carga: as sessões já existem e a aplicação valida tokens só na API de
integração. Ainda assim, ele é o maior consumidor de memória do ambiente, a 83% do seu limite.

### 3.3 De onde vêm as 64.897 requisições

O número é a **soma das duas execuções**, com o aquecimento. Uma versão anterior deste documento citava
ao lado dele a média de 49,2 req/s, que é outra conta: total de requisições dividido pelos 660 s de cada
execução, com o minuto de aquecimento a 20/s puxando a média para baixo.

| Parcela | Execução 1 | Execução 2 | Soma |
|---|---|---|---|
| Aquecimento: 20 iterações/s × 60 s | 1.200 | 1.200 | 2.400 |
| Carga medida: 50 iterações/s × 600 s | 30.000 | 30.000 | 60.000 |
| Iterações nas bordas das duas fases | 1 | 2 | 3 |
| **Iterações concluídas** | **31.201** | **31.202** | **62.403** |
| Leitura extra de quem altera tarefa (4% das iterações) | 1.247 | 1.247 | 2.494 |
| **Requisições (k6)** | **32.448** | **32.449** | **64.897** |
| Média do k6 em 660 s | 49,163/s | 49,165/s | — |
| Iterações descartadas | 0 | 0 | 0 |
| Requisições com falha | 0 (0,00%) | 0 (0,00%) | 0 |

**Fora dessa conta**, porque são feitos antes com `curl` e não passam pelo k6: a autenticação (4 logins
por execução) e a preparação (420 criações por execução: 4 organizações, 16 projetos e 400 tarefas).

**O que não foi separado:** o relatório daquelas execuções não dividia requisições por fase; a divisão
acima vem da taxa configurada e fecha com os totais registrados. Desde então o roteiro reporta
iterações e requisições de cada fase, e as descartadas (`requests-by-phase.txt`).

**Volume trafegado por execução:** cerca de 69 MB recebidos e 12 MB enviados.

### 3.4 Limitações do experimento

- **O gerador de carga divide as 4 vCPU com o servidor**, sem rede entre eles: a latência medida não
  inclui rede, TLS nem proxy.
- **Quatro pessoas e cerca de 2.000 tarefas** não representam um banco com anos de uso. Os planos com
  volume maior foram medidos à parte, por consulta.
- **50 req/s é a hipótese, não o limite.** A saturação não foi procurada.
- **Sem login, convite ou administração de membros na mistura**, e nenhuma quota perto do limite.
- **Duas execuções** não bastam para intervalo de confiança; os máximos variam entre elas (seção 3.1).
- **Vale para `0c24a6f`.** Mudança relevante de consulta ou de pool pede nova medição.

## 4. Achado: o Tempo morria por memória em ciclo

A carga revelou um defeito fora da aplicação. O Tempo do profile `observability` estava em ciclo de
reinício: **66 mortes por memória (OOMKilled)** antes e durante a execução 1. Os traces se perdiam
("Exporting failed. Dropping data" no collector), e nenhum alerta disparou, porque a pilha de
observabilidade não monitorava a si mesma. Hoje monitora
([observabilidade](../operations/OBSERVABILITY.md), seção 5).

| Etapa | Evidência | Ação |
|---|---|---|
| Causa 1: bloco do ingester grande demais | Primeira falha de exportação 38 min depois de o Tempo subir. O padrão mantém o bloco em memória por até 30 min ou 500 MB; cortá-lo passa dos 256 MiB, e cada reinício reproduz o mesmo bloco do WAL | Blocos de até 5 min ou 16 MiB; `GOMEMLIMIT` |
| Causa 2: compactação | Na execução 2, uma morte durante "compacting block" de três blocos de cerca de 10 MB em disco | Compactação com menos traces lidos antecipadamente e buffer de saída menor; limite de 384 MiB com `GOMEMLIMIT` de 300 MiB |
| Validação | Ver a seção 5 | — |

**Impacto na medição:** nenhum sobre os números da aplicação. A exportação de telemetria é
assíncrona, e o collector descartava os traces sem atrasar as respostas: as duas execuções, com e
sem o Tempo caindo, deram a mesma latência.

## 5. Resistência do Tempo depois da correção

Execução 3: a mesma carga, com 12 min a 50 req/s, depois da segunda parte da correção.

| Medida | Resultado |
|---|---|
| Reinícios do Tempo | 0 (antes: 66 e 1) |
| Compactações concluídas | 6 |
| Pico de memória do Tempo | 302 MiB de 384 MiB (79%) |
| Aplicação | p95 de leitura de 2,71 ms; 0 falhas em 38.689 requisições |

A margem de 21% vale para 100% de amostragem a 50 req/s. Mais carga com a mesma amostragem exige
mais memória para o Tempo ou amostragem menor; o padrão da aplicação é 10%.

## 6. Memória da máquina de referência (`FND-10`)

**Simulação, não o notebook.** O critério pede `./gradlew :backend:test`, `docker compose up --wait`
e `scripts/smoke-test.sh` executados no notebook de 4 GB. A sessão não tem acesso a ele. Em vez de
somar estimativas, a simulação põe o ambiente inteiro dentro de um cgroup de memória com limite
imposto pelo kernel (`scripts/performance/memory-budget-simulation.sh`):

- os contêineres do conjunto core entram nele por `cgroup_parent` e continuam com seus próprios
  limites;
- o Gradle sobe de um shell que entrou no mesmo cgroup.

A sequência roda o ambiente do zero (volume apagado), o smoke, `:backend:test` com **todas as
tarefas refeitas** (compilação incluída, pior caso do ciclo de desenvolvimento) enquanto o ambiente
roda, e o smoke de novo.

| Orçamento | Pico residente (amostrado a cada 2 s) | Pico com cache de páginas (kernel) | Limite atingido | Mortes por memória | Etapas |
|---|---|---|---|---|---|
| **4 GiB** | 2.141 MiB | 2.670 MiB | 0 vezes | 0 | Subida 27 s, smoke 34/34, compilação e 1.443 testes em 24 s, smoke 34/34 |
| **2,75 GiB** (premissa: 1,25 GiB para sistema, área de trabalho e IDE) | 2.198 MiB | 2.509 MiB | 0 vezes | 0 | Subida 26 s, smoke 34/34, compilação e testes em 23 s, smoke 34/34 |

**Leitura:**

- **Com 4 GiB inteiros, sobra margem: 1,9 GiB além do pico residente.**
- **Com 2,75 GiB, a margem cai para cerca de 550 MiB residentes.** O cache de páginas chegou a 85%
  do orçamento sem precisar recuperar memória (`failcnt` 0).
- **O Keycloak é o maior consumidor (565 a 632 MiB, 74 a 82% do seu limite), seguido pelo daemon
  do Gradle e pelo worker de testes durante a compilação.**
- **Nenhum ajuste de limite foi necessário.**

**O que a simulação não reproduz:**

- **O daemon do Docker, o containerd e os shims rodam fora do cgroup:** cerca de 100 a 150 MiB no
  notebook.
- **No macOS e no Windows, o Docker Desktop roda numa VM com memória própria, configurada à parte.**
- **CPU e disco são os desta máquina (4 vCPU), não os do notebook.**
- **O profile `observability` não entra:** com ele, são mais 1.248 MiB de limites, e não cabe com
  folga em 4 GB junto com o ciclo de desenvolvimento.

**O `FND-10` continua pendente da medição no notebook,** com os mesmos comandos:

```bash
scripts/performance/memory-budget-simulation.sh 4G
```

Basta o Linux com cgroups e o driver `cgroupfs` do Docker. Em outro sistema, use `docker stats`
durante os três comandos do critério.

## 7. Como repetir

```bash
docker compose --profile observability up --detach --wait   # ou só o conjunto core
RATE=50 DURATION=10m scripts/performance/load-test.sh /tmp/val02
```

Saídas em `/tmp/val02`:

- `k6-summary.json` (todas as métricas por operação);
- `requests-by-phase.txt` (iterações e requisições do aquecimento e da carga medida, e descartadas);
- `k6-output.txt`;
- `container-stats.csv` (CPU e memória a cada 5 s);
- `server-side.txt` (Prometheus, quando o profile está ativo).

Para comparar com esta linha de base, repita no mesmo commit e com o mesmo dataset, e registre a
máquina.
