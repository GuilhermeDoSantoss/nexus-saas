# Nexus SaaS application image: the backend and the interface it serves on the same origin.
#
# Four build steps, one runtime image:
#   build    compiles and packages the executable jar from source with the pinned Gradle version.
#            The CI pipeline replaces this stage with the jar its test job built and tested
#            (`--build-context build=<dir>`), so the image build downloads nothing from Maven
#            Central there; local builds still run it (FND-13);
#   web      builds the interface (frontend/) with the pinned Node.js version. The CI pipeline
#            replaces this stage too, with the build output its frontend job linted, tested and
#            built (`--build-context web=<dir>`); local builds still run it (WEB-01);
#   layers   splits the jar into layers ordered by change frequency (dependencies first);
#   runtime  JRE only, non-root user, no build tooling, no Node.js and no source code.
#
# The runtime base is the Ubuntu (glibc) variant of Temurin, the JDK's reference platform. The
# Alpine variant of the same JRE carried 19 fixable HIGH findings in OS packages when this file
# was written; this one carried 2, all removed by the patch step below (docs/architecture/STACK.md).
#
# Every base image is pinned by tag AND digest (enforced by InfrastructureImagePinningTest).
# The Gradle version below must match gradle/wrapper/gradle-wrapper.properties (same test).

FROM gradle:8.14.9-jdk21-alpine@sha256:86055155d352a434da0de8dd7705536fc7c56a27929a11ffbf70f257f1a3af61 AS build
WORKDIR /workspace

# Optional, for networks that intercept TLS and require an HTTP proxy (corporate or sandboxed
# builders). Both are no-ops by default:
#   --secret id=extra_ca_cert,src=<pem>   CA certificate trusted only inside this build step
#   --build-arg BUILD_JVM_OPTS="-Dhttps.proxyHost=... -Dhttps.proxyPort=..."
ARG BUILD_JVM_OPTS=""
RUN --mount=type=secret,id=extra_ca_cert,required=false \
    if [ -s /run/secrets/extra_ca_cert ]; then \
      keytool -importcert -noprompt -cacerts -storepass changeit \
        -alias build-extra-ca -file /run/secrets/extra_ca_cert; \
    fi

# Build definition first: the plugins and every jar needed to compile and package are downloaded
# in this layer, which is reused until the build definition, the catalog or a lockfile changes. In
# CI the layer comes from the GitHub Actions cache, so a source-only change downloads nothing from
# Maven Central (FND-13).
COPY settings.gradle.kts gradle.properties settings-gradle.lockfile ./
COPY gradle/libs.versions.toml gradle/libs.versions.toml
COPY backend/build.gradle.kts backend/gradle.lockfile backend/buildscript-gradle.lockfile backend/
RUN JAVA_TOOL_OPTIONS="${BUILD_JVM_OPTS}" gradle --no-daemon :backend:resolveImageDependencies

# Tests are a gate of the pipeline (./gradlew check), not of the image build.
# --offline: packaging must use only what the layer above downloaded. A dependency it missed fails
# here, visibly, instead of being fetched on every source change.
COPY backend/src/main backend/src/main
RUN JAVA_TOOL_OPTIONS="${BUILD_JVM_OPTS}" gradle --no-daemon --offline :backend:bootJar

# Builds the interface. Node.js exists in this stage only: the runtime image receives the build
# output (static files) and nothing else. The version is the one frontend/.nvmrc names.
FROM node:22.23.5-bookworm-slim@sha256:be979e5523c76fa4d5ca4ebd3099078f220aa47ec39c48ad5b5df9314debd6eb AS web
WORKDIR /workspace/frontend

# Manifest and lockfile first: the dependencies are installed in this layer, which is reused until
# one of them changes. `npm ci` installs exactly what the lockfile records and verifies every
# package against the integrity hash stored there; a lockfile that does not match the manifest
# fails the build instead of being rewritten.
#
# NODE_EXTRA_CA_CERTS: same optional secret as the build stage above, for networks that intercept
# TLS. Added to the trust of this step only. A proxy is taken from the standard
# `--build-arg https_proxy=...`.
COPY frontend/package.json frontend/package-lock.json frontend/.npmrc ./
RUN --mount=type=secret,id=extra_ca_cert,required=false \
    if [ -s /run/secrets/extra_ca_cert ]; then export NODE_EXTRA_CA_CERTS=/run/secrets/extra_ca_cert; fi \
    && npm ci

# Only what the build reads: the pages, the build configuration and the sources. Lint, unit and
# browser tests are gates of the pipeline, not of the image build.
#
# Every page file is copied, by pattern, and vite.config.js decides which ones are built. A list of
# names here would have to follow each new page, and the pipeline would not notice it lagging
# behind: its image job replaces this stage with the output of the frontend job, so only a local
# `docker compose up --build` would fail. The style guide page comes along and is not built.
COPY frontend/*.html frontend/vite.config.js frontend/content-security-policy.js ./
COPY frontend/src src
RUN npm run build

FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25 AS layers
WORKDIR /workspace
COPY --from=build /workspace/backend/build/libs/nexus-backend.jar application.jar
RUN java -Djarmode=tools -jar application.jar extract --layers --destination extracted

FROM eclipse-temurin:21.0.13.1_2-jre-noble@sha256:db4cf61361c5cea7f09b6bbfecfc909f5be488e00f8fb03a17c4426df1e05a25 AS runtime

# Operating-system security patches. A digest-pinned base is immutable, so fixes published after
# it was built only reach the image through this step; the vulnerability gate in CI is what tells
# whether it is still enough. Trade-off: the layer depends on the distribution mirror at build
# time and is not bit-for-bit reproducible. Bumping the base digest stays the primary fix.
#
# Fail closed: by default `apt-get update` exits 0 when the mirror is unreachable, which would
# turn this step into a silent no-op and ship the unpatched base; Error-Mode=any makes it fail.
#
# HTTPS is used for the mirror so the step also works behind proxies that only tunnel TLS, which
# take the standard `--build-arg https_proxy=...`. The optional extra_ca_cert secret is ADDED to
# the system trust for this step only (never replacing it, never persisted in the image).
#
# Freshness: with a layer cache, this step would be reused for as long as the base image stays
# the same, freezing the patch level of the first build. OS_PATCH_DATE is part of the step's cache
# key: the CI pipeline passes the current UTC date, so the patches are fetched again at least once
# a day (FND-13). Local builds leave it empty and keep their own cache; `--no-cache` refreshes them.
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

# Fixed numeric identity: orchestrators can enforce "run as non-root" without resolving names.
RUN groupadd --system --gid 10001 nexus \
    && useradd --system --uid 10001 --gid nexus --no-create-home --shell /usr/sbin/nologin nexus \
    && mkdir -p /var/log/nexus && chown 10001:10001 /var/log/nexus
# /var/log/nexus: where the application also writes its structured logs when LOGGING_FILE_NAME
# points there (Compose does), for the collector of the observability profile (OBS-03). Created
# here, owned by the application user, so a named volume mounted on it starts with that owner and
# the read-only root filesystem stays read-only.
WORKDIR /application

# Least-changing layers first so a code-only change reuses the dependency layers.
COPY --from=layers /workspace/extracted/dependencies/ ./
COPY --from=layers /workspace/extracted/spring-boot-loader/ ./
COPY --from=layers /workspace/extracted/snapshot-dependencies/ ./
COPY --from=layers /workspace/extracted/application/ ./

# The built interface, next to the application and outside its archive: the pages of the catalog
# and their assets/ directory. Owned by root and only readable by the application user, like the
# rest of /application. NEXUS_WEB_ROOT is how the application finds it (nexus.web.root has no
# default: it refuses to start without the pages, or over an incomplete copy of them).
COPY --from=web /workspace/frontend/dist/ ./web/
ENV NEXUS_WEB_ROOT="file:/application/web/"

USER 10001:10001
EXPOSE 8080

# Heap is sized from the container memory limit; an OutOfMemoryError terminates the process so the
# orchestrator restarts it instead of leaving a half-alive instance in rotation.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"

# Liveness only: readiness (which includes the database) is for the orchestrator, and a database
# outage must not make the container runtime kill a healthy process.
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health/liveness || exit 1

ENTRYPOINT ["java", "-jar", "application.jar"]
