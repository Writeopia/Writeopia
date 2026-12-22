FROM ghcr.io/graalvm/jdk-community:21

# Create non-root user for security
RUN groupadd --gid 1001 appgroup && \
    useradd --uid 1001 --gid appgroup --shell /bin/false appuser

WORKDIR /app
# Owned by the app's user, and the jar copied with that owner: a chown after the
# COPY would store the jar a second time in its own layer.
RUN chown appuser:appgroup /app

COPY --chown=appuser:appgroup ./build/libs/documents-all.jar documents-all.jar

USER appuser

# Cloud Run will inject PORT env var (defaults to 8080)
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "documents-all.jar"]
