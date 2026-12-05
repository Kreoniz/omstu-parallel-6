FROM ghcr.io/jdx/mise:2026.10.7-debian AS build
WORKDIR /app
COPY mise.toml pom.xml ./
COPY src/ src/
RUN --mount=type=cache,target=/mise/installs,sharing=locked \
    --mount=type=cache,target=/root/.m2,sharing=locked \
    mise trust && mise run build:frameworks && cp -a "$(mise where java)" /opt/java

FROM debian:13-slim
WORKDIR /app
COPY --from=build /opt/java /opt/java
COPY --from=build /app/target/parallel-labs.jar ./
COPY --from=build /app/target/dependency/ ./dependency/
COPY docker/lab7.sh ./
ENTRYPOINT ["/bin/sh", "/app/lab7.sh"]
