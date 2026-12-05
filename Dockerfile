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
ADD https://github.com/spring-projects/spring-framework.git#v7.0.9 /project
ENTRYPOINT ["/opt/java/bin/java", "-cp", "/app/parallel-labs.jar:/app/dependency/*", "lab7.Main"]
CMD ["/project"]
