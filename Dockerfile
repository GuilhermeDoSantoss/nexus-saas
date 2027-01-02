# Imagem da aplicação Nexus SaaS: o backend e a interface que ele serve na mesma origem.
#
# Quatro etapas de build, uma imagem de execução:
#   build    compila e empacota o jar executável a partir do código, com a versão fixada do Gradle.
#            O pipeline de CI troca esta etapa pelo jar que o job de testes construiu e testou
#            (`--build-context build=<dir>`), e assim o build da imagem não baixa nada do Maven
#            Central lá; builds locais ainda a executam (FND-13);
#   web      constrói a interface (frontend/) com a versão fixada do Node.js. O pipeline de CI
#            também troca esta etapa, pela saída do build que o job de frontend passou pelo lint,
#            testou e construiu (`--build-context web=<dir>`); builds locais ainda a executam
#            (WEB-01);
#   layers   separa o jar em camadas ordenadas pela frequência de mudança (dependências primeiro);
#   runtime  só a JRE, usuário sem privilégios, sem ferramenta de build, sem Node.js e sem o código.
#
# A base de execução é a variante Ubuntu (glibc) do Temurin, a plataforma de referência do JDK. A
# variante Alpine da mesma JRE trazia 19 achados HIGH com correção disponível em pacotes do sistema
# quando este arquivo foi escrito; esta trazia 2, os dois removidos pelo passo de correções abaixo
# (docs/architecture/STACK.md).
#
# Toda imagem base é fixada por tag E digest (cobrado por InfrastructureImagePinningTest). A versão
# do Gradle abaixo precisa ser a mesma de gradle/wrapper/gradle-wrapper.properties (mesmo teste).

FROM gradle:8.14.9-jdk21-alpine@sha256:86055155d352a434da0de8dd7705536fc7c56a27929a11ffbf70f257f1a3af61 AS build
WORKDIR /workspace

# Opcional, para redes que interceptam TLS e exigem um proxy HTTP (ambientes de build corporativos
# ou isolados). Por padrão os dois não fazem nada:
#   --secret id=extra_ca_cert,src=<pem>   certificado de CA aceito só dentro deste passo do build
#   --build-arg BUILD_JVM_OPTS="-Dhttps.proxyHost=... -Dhttps.proxyPort=..."
ARG BUILD_JVM_OPTS=""
RUN --mount=type=secret,id=extra_ca_cert,required=false \
    if [ -s /run/secrets/extra_ca_cert ]; then \
      keytool -importcert -noprompt -cacerts -storepass changeit \
        -alias build-extra-ca -file /run/secrets/extra_ca_cert; \
    fi

# Primeiro a definição do build: os plugins e todo jar necessário para compilar e empacotar são
# baixados nesta camada, que é reaproveitada até a definição, o catálogo ou um lockfile mudar. No CI
# a camada vem do cache do GitHub Actions, e assim uma mudança só de código não baixa nada do Maven
# Central (FND-13).
COPY settings.gradle.kts gradle.properties settings-gradle.lockfile ./
COPY gradle/libs.versions.toml gradle/libs.versions.toml
COPY backend/build.gradle.kts backend/gradle.lockfile backend/buildscript-gradle.lockfile backend/
RUN JAVA_TOOL_OPTIONS="${BUILD_JVM_OPTS}" gradle --no-daemon :backend:resolveImageDependencies

# Os testes são um gate do pipeline (./gradlew check), e não do build da imagem. --offline: o
# empacotamento só pode usar o que a camada acima baixou. Uma dependência que ela tenha deixado
# passar falha aqui, à vista, em vez de ser buscada a cada mudança de código.
COPY backend/src/main backend/src/main
RUN JAVA_TOOL_OPTIONS="${BUILD_JVM_OPTS}" gradle --no-daemon --offline :backend:bootJar

# Constrói a interface. O Node.js existe só nesta etapa: a imagem de execução recebe a saída do
# build (arquivos estáticos) e mais nada. A versão é a que frontend/.nvmrc nomeia.
FROM node:22.23.5-bookworm-slim@sha256:be979e5523c76fa4d5ca4ebd3099078f220aa47ec39c48ad5b5df9314debd6eb AS web
WORKDIR /workspace/frontend

# Primeiro o manifesto e o lockfile: as dependências são instaladas nesta camada, que é
# reaproveitada até um deles mudar. O `npm ci` instala exatamente o que o lockfile registra e
# confere cada pacote com o hash de integridade guardado ali; um lockfile que não corresponde ao
# manifesto falha o build em vez de ser reescrito.
#
# NODE_EXTRA_CA_CERTS: o mesmo segredo opcional da etapa de build acima, para redes que interceptam
# TLS. É somado à confiança só deste passo. Um proxy é lido do `--build-arg https_proxy=...` padrão.
COPY frontend/package.json frontend/package-lock.json frontend/.npmrc ./
RUN --mount=type=secret,id=extra_ca_cert,required=false \
    if [ -s /run/secrets/extra_ca_cert ]; then export NODE_EXTRA_CA_CERTS=/run/secrets/extra_ca_cert; fi \
    && npm ci

# Só o que o build lê: as páginas, a configuração do build e os fontes. Lint, testes de módulos e
# testes de navegador são gates do pipeline, e não do build da imagem.
#
# Todo arquivo de página é copiado, por padrão de nome, e é o vite.config.js que decide quais são
# construídas. Uma lista de nomes aqui teria de acompanhar cada página nova, e o pipeline não
# notaria que ela ficou para trás: o job de imagem de lá troca esta etapa pela saída do job de
# frontend, então só um `docker compose up --build` local falharia. A página do guia de estilo vem
# junto e não é construída.
COPY frontend/*.html frontend/vite.config.js frontend/content-security-policy.js ./
COPY frontend/src src
RUN npm run build

FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25 AS layers
WORKDIR /workspace
COPY --from=build /workspace/backend/build/libs/nexus-backend.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25 AS runtime

# Correções de segurança do sistema operacional. Uma base fixada por digest é imutável, então as
# correções publicadas depois dela só chegam à imagem por este passo; quem diz se ele ainda basta é
# o gate de vulnerabilidades do CI. O custo: a camada depende do espelho da distribuição na hora do
# build e não é reproduzível bit a bit. Subir o digest da base continua sendo a correção principal.
#
# Recusa por segurança: por padrão o `apt-get update` termina com 0 quando o espelho não responde.
# Este passo ficaria sem efeito, em silêncio, e a base seria entregue sem correções; Error-Mode=any
# o faz falhar.
#
# O espelho é usado por HTTPS para o passo também funcionar atrás de proxies que só encaminham TLS,
# que recebem o `--build-arg https_proxy=...` padrão. O segredo opcional extra_ca_cert é SOMADO à
# confiança do sistema só neste passo (nunca a substitui, nunca fica na imagem).
#
# Atualidade: com cache de camadas, este passo seria reaproveitado enquanto a imagem base fosse a
# mesma, congelando as correções do primeiro build. OS_PATCH_DATE faz parte da chave de cache do
# passo: o pipeline de CI passa a data UTC atual, e assim as correções são buscadas de novo ao menos
# uma vez por dia (FND-13). Builds locais a deixam vazia e mantêm o próprio cache; `--no-cache` as
# atualiza.
ARG OS_PATCH_DATE=""
RUN --mount=type=secret,id=extra_ca_cert,required=false \
    echo "OS patch level requested for: ${OS_PATCH_DATE:-local build}" \
    && sed -i 's|http://|https://|g' /etc/apt/sources.list.d/ubuntu.sources \
    && cat /etc/ssl/certs/ca-certificates.crt > /tmp/apt-trust.pem \
    && if [ -s /run/secrets/extra_ca_cert ]; then cat /run/secrets/extra_ca_cert >> /tmp/apt-trust.pem; fi \
    && chmod 0444 /tmp/apt-trust.pem \
    && APT_OPTS="-o Acquire::https::CAInfo=/tmp/apt-trust.pem -o APT::Update::Error-Mode=any" \
    && apt-get ${APT_OPTS} update \
    && DEBIAN_FRONTEND=noninteractive apt-get ${APT_OPTS} upgrade -y --no-install-recommends \
    && rm -rf /tmp/apt-trust.pem /var/lib/apt/lists/* /var/cache/apt/archives/*

# Identidade numérica fixa: orquestradores podem exigir "rodar sem root" sem resolver nomes.
RUN groupadd --system --gid 10001 nexus \
    && useradd --system --uid 10001 --gid nexus --no-create-home --shell /usr/sbin/nologin nexus \
    && mkdir -p /var/log/nexus && chown 10001:10001 /var/log/nexus
# /var/log/nexus: onde a aplicação também escreve os logs estruturados quando LOGGING_FILE_NAME
# aponta para lá (o Compose aponta), para o coletor do profile de observabilidade (OBS-03). Criado
# aqui, pertencendo ao usuário da aplicação, para que um volume nomeado montado nele comece com esse
# dono e o sistema de arquivos raiz continue só para leitura.
WORKDIR /application

# Primeiro as camadas que menos mudam, para uma mudança só de código reaproveitar a das
# dependências.
COPY --from=layers /workspace/extracted/dependencies/ ./
COPY --from=layers /workspace/extracted/spring-boot-loader/ ./
COPY --from=layers /workspace/extracted/snapshot-dependencies/ ./
COPY --from=layers /workspace/extracted/application/ ./

# A interface construída, ao lado da aplicação e fora do arquivo dela: as páginas do catálogo e o
# diretório assets/. Pertence ao root e só pode ser lida pelo usuário da aplicação, como o resto de
# /application. É por NEXUS_WEB_ROOT que a aplicação a encontra (nexus.web.root não tem valor
# padrão: ela recusa subir sem as páginas, ou sobre uma cópia incompleta delas).
COPY --from=web /workspace/frontend/dist/ ./web/
ENV NEXUS_WEB_ROOT="file:/application/web/"

USER 10001:10001
EXPOSE 8080

# O heap é dimensionado pelo limite de memória do contêiner; um OutOfMemoryError encerra o processo
# para o orquestrador reiniciá-lo, em vez de deixar uma instância meio viva recebendo requisições.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"

# Só a liveness: a readiness (que inclui o banco) é para o orquestrador, e uma indisponibilidade do
# banco não pode fazer o runtime de contêineres matar um processo saudável.
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health/liveness || exit 1

ENTRYPOINT ["java", "-jar", "application.jar"]
