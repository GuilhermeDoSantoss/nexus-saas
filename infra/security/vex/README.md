# Análise de vulnerabilidades da imagem do PostgreSQL (VEX)

> **English summary.** The pinned PostgreSQL image has 33 HIGH or CRITICAL findings with a published
> fix (31 CVEs): 30 in the Go standard library of `gosu` and one in the `wget` of busybox, reported
> for three packages. No official image without them exists today. Each one was checked against the
> binary with govulncheck and declared in `postgres.openvex.json`, only for this digest. The declarations
> are a dated analysis, not a permanent exemption: they are reviewed by 2027-01-25 at the latest.

**Imagem analisada:** `postgres:17.12-alpine`, digest
`sha256:84962f84a57fd2e6333de040999ad81cb6497e10bbf428579955fec06c5db325` (Alpine 3.25.1).
**Análise:** 2026-12-26. **Reavaliar até:** 2027-01-25. **Estado:** aceita pelo responsável em
2026-12-27, de forma condicionada: **somente para este digest** e enquanto a justificativa de cada
CVE (seção 6) continuar comprovada pelas evidências das seções 3 e 4. Mudança de digest,
vulnerabilidade nova ou evidência que contrarie uma das declarações exige nova avaliação antes de
qualquer aceite. Os 33 achados continuam na imagem: estão declarados como não exploráveis neste
uso, e não corrigidos.

## 1. Resultado, com e sem o VEX

| Varredura (Trivy 0.77.0, HIGH e CRITICAL com correção publicada) | Achados | CVEs | Código de saída |
|---|---|---|---|
| **Sem VEX** | 33 (1 CRITICAL, 32 HIGH) | 31 | 1 com `--exit-code 1` |
| **Com VEX** | 0 no gate; os mesmos 33 continuam listados com `--show-suppressed` | 31 declaradas | 0 |

O filtro do scanner não mudou: o mesmo limiar, as mesmas CVEs e o mesmo digest de antes. Um achado
novo, ou o mesmo em outro digest, faz o job `Infrastructure image scan` falhar.

## 2. Correção do registro anterior

A versão anterior afirmava que o `gosu` **não era executado**. Está errado. O entrypoint oficial começa
como root e, na linha 348, executa `exec gosu postgres "$BASH_SOURCE" "$@"`: o `gosu` roda a cada
inicialização, como root. A conclusão das declarações não depende daquela frase, mas a justificativa
foi refeita sem ela.

A versão anterior também usava a ausência de símbolos vista com `strings` como prova única. Ela foi
substituída pelas evidências abaixo, independentes entre si.

## 3. Evidências sobre o `gosu`

Binário: `/usr/local/bin/gosu` 1.20.0, Go 1.24.6, SHA-256
`b1892636c281590f34bc63c1118f058cd9de66c4ea463772e3909672d8b302ac`.

| Evidência | Como | Resultado |
|---|---|---|
| Análise de vulnerabilidades do próprio projeto Go | `govulncheck` 1.11.0, modo binário, nível de símbolo, base de 2026-12-16 | 0 vulnerabilidades com símbolo presente. 29 das 30 CVEs só casam pela versão do Go; uma (`os.Root`) tem o pacote ligado, sem as funções vulneráveis |
| A ferramenta enxerga o binário | `file`: não é *stripped*; módulos lidos do binário: `github.com/moby/sys/user` 0.4.1 e `golang.org/x/sys` 0.1.0 | A ausência de símbolos significa ausência de código, não falta de informação |
| Comportamento em execução | `strace` de uma troca de usuário feita pelo `gosu` | Nenhuma chamada de rede; abre `/etc/passwd` e `/etc/group` e se substitui pelo programa pedido |
| Entrada | Leitura do entrypoint e do código do `gosu` 1.20 | Usuário e comando fixados pelo entrypoint; nada vem de cliente do banco |

**A CRITICAL (CVE-2025-68121)** está no handshake de `crypto/tls`. O `gosu` não faz TLS nem abre
conexão, e o pacote não está no binário. O TLS do PostgreSQL usa OpenSSL, não o código do Go.

**Risco residual.** O `govulncheck` depende da base de vulnerabilidades do Go: um aviso com a lista de
funções incompleta não seria visto. Se um dos defeitos estivesse de fato no binário, ele seria
executado como root no início do contêiner, com entrada que só quem controla o Compose escolhe.

## 4. O achado do busybox (CVE-2026-124747)

O código vulnerável **está na imagem**: `/usr/bin/wget` aponta para `/bin/busybox`. O defeito aparece ao
retomar um download por FTP de um servidor hostil. O entrypoint, o healthcheck (`pg_isready`) e os
scripts de `infra/postgres/init` não chamam `wget` nem `ssl_client`. **Risco residual:** quem já executa
comandos dentro do contêiner pode chamar o `wget`.

## 5. Alternativas verificadas em 2026-12-26

| Alternativa | Achados | Avaliação |
|---|---|---|
| Tag mais nova (`17-alpine`, `17.12-alpine`) | 33 | É o digest já fixado; não há `17.13` publicada |
| `17.12-alpine3.23` | 52 | Pior: mais pacotes sem correção |
| `17.12-trixie` e `17.12-bookworm` | 30 | Elimina só o busybox. Custa cerca de 200 MB e muda a libc e a ordenação de texto (collation), com reindexação de bancos existentes |
| Imagem própria com `busybox` atualizado e `su-exec` no lugar do `gosu` | Não medido | O repositório do Alpine é bloqueado neste ambiente, então o build não pôde ser provado. O projeto passaria a manter uma imagem de banco |
| Iniciar o contêiner como `postgres`, sem passar pelo `gosu` | 33 no scanner | Tira o `gosu` do caminho de execução, mas não do relatório; volumes já criados precisam ter o dono certo |

**Recomendação:** manter a imagem oficial e as declarações até a reavaliação. Se o publicador não
reconstruir a imagem até lá, decidir entre a imagem própria e iniciar como `postgres`.

## 6. Declaração por CVE

| CVE | Aviso do Go | Componente | No binário | Corrigido em |
|---|---|---|---|---|
| CVE-2026-124747 | — | busybox (`wget`) | presente, não executado | 1.38.0-r12 |
| CVE-2025-68121 | GO-2026-4337 | `crypto/tls` | pacote ausente | 1.24.13, 1.25.7, 1.26.0-rc.3 |
| CVE-2025-61726 | GO-2026-4341 | `net/url` | pacote ausente | 1.24.12, 1.25.6 |
| CVE-2025-61729 | GO-2025-4155 | `crypto/x509` | pacote ausente | 1.24.11, 1.25.5 |
| CVE-2026-111943 | GO-2026-6809 | `crypto/x509` | pacote ausente | 1.26.10, 1.27.3 |
| CVE-2026-25679 | GO-2026-4601 | `net/url` | pacote ausente | 1.25.8, 1.26.1 |
| CVE-2026-27145 | GO-2026-5037 | `crypto/x509` | pacote ausente | 1.25.11, 1.26.4 |
| CVE-2026-32280 | GO-2026-4947 | `crypto/x509` | pacote ausente | 1.25.9, 1.26.2 |
| CVE-2026-32281 | GO-2026-4946 | `crypto/x509` | pacote ausente | 1.25.9, 1.26.2 |
| CVE-2026-32283 | GO-2026-4870 | `crypto/tls` | pacote ausente | 1.25.9, 1.26.2 |
| CVE-2026-33811 | GO-2026-4981 | `net` | pacote ausente | 1.25.10, 1.26.3 |
| CVE-2026-33814 | GO-2026-4918 | `net/http` | pacote ausente | 1.25.10, 1.26.3 |
| CVE-2026-33818 | GO-2026-5972 | `encoding/asn1` | pacote ausente | 1.25.13, 1.26.6, 1.27.0-rc.3 |
| CVE-2026-39820 | GO-2026-4986 | `net/mail` | pacote ausente | 1.25.10, 1.26.3 |
| CVE-2026-39821 | GO-2026-5026 | `net/http`, `net/http/internal/http2` | pacote ausente | 1.25.13, 1.26.6, 1.27.0-rc.3 |
| CVE-2026-39822 | GO-2026-4970 | `os` | pacote ligado, função vulnerável ausente | 1.25.12, 1.26.5, 1.27.0-rc.2 |
| CVE-2026-39836 | GO-2026-4971 | `net` | pacote ausente | 1.25.10, 1.26.3 |
| CVE-2026-42499 | GO-2026-4977 | `net/mail` | pacote ausente | 1.25.10, 1.26.3 |
| CVE-2026-42504 | GO-2026-5038 | `mime` | pacote ausente | 1.25.11, 1.26.4 |
| CVE-2026-56853 | GO-2026-6089 | `net/http` | pacote ausente | 1.25.13, 1.26.6, 1.27.0-rc.3 |
| CVE-2026-56858 | GO-2026-6091 | `html/template` | pacote ausente | 1.25.13, 1.26.6, 1.27.0-rc.3 |
| CVE-2026-56859 | GO-2026-6088 | `encoding/xml` | pacote ausente | 1.25.13, 1.26.6, 1.27.0-rc.3 |
| CVE-2026-56860 | GO-2026-6218 | `net/url` | pacote ausente | 1.25.13, 1.26.6, 1.27.0-rc.3 |
| CVE-2026-56862 | GO-2026-6090 | `crypto/tls` | pacote ausente | 1.25.13, 1.26.6, 1.27.0-rc.3 |
| CVE-2026-78667 | GO-2026-6609 | `net/http` | pacote ausente | 1.26.9, 1.27.2 |
| CVE-2026-78669 | GO-2026-6611 | `net/http`, `net/http/internal/http2` | pacote ausente | 1.26.9, 1.27.2 |
| CVE-2026-97031 | GO-2026-6607 | `crypto/tls` | pacote ausente | 1.26.9, 1.27.2 |
| CVE-2026-97044 | GO-2026-7051 | `net/http`, `net/http/internal/http2`, `net/http/internal/httpcommon` | pacote ausente | 1.26.12, 1.27.5 |
| CVE-2026-97048 | GO-2026-7037 | `mime/multipart`, `net/http`, `net/http/httputil` | pacote ausente | 1.26.12, 1.27.5 |
| CVE-2026-97049 | GO-2026-7039 | `mime/multipart` | pacote ausente | 1.26.12, 1.27.5 |
| CVE-2026-97053 | GO-2026-7049 | `net/http` | pacote ausente | 1.26.12, 1.27.5 |

## 7. Quando reavaliar

- até **2027-01-25**, mesmo sem mudança;
- quando o digest em `versions.lock` mudar: as declarações deixam de valer e são refeitas ou removidas;
- quando o CI acusar um achado novo;
- quando a base do Go mudar a lista de funções de um dos avisos.

## 8. Como repetir

```bash
image=$(grep -o 'postgres:17[^ ]*@sha256:[0-9a-f]*' compose.yaml | head -1)

# Sem e com o VEX
trivy image --scanners vuln --severity HIGH,CRITICAL --ignore-unfixed "$image"
trivy image --scanners vuln --severity HIGH,CRITICAL --ignore-unfixed \
  --vex infra/security/vex/postgres.openvex.json --show-suppressed --exit-code 1 "$image"

# O binário
container=$(docker create "$image") && docker cp "$container:/usr/local/bin/gosu" /tmp/gosu && docker rm "$container"
sha256sum /tmp/gosu
govulncheck -mode binary -scan symbol /tmp/gosu
```
