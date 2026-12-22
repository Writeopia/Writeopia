# The communication service on the JVM, for local runs. Production runs Dockerfile.native.
FROM ghcr.io/graalvm/jdk-community:21

RUN groupadd --gid 1001 appgroup && \
    useradd --uid 1001 --gid appgroup --shell /bin/false appuser

WORKDIR /app
RUN chown appuser:appgroup /app

COPY --chown=appuser:appgroup ./build/libs/communication-all.jar communication-all.jar

USER appuser

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "communication-all.jar"]
