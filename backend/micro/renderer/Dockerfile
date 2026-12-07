# Playwright's image: Java, Chromium and the libraries it needs, at the version of the Java client
# (libs.versions.toml: playwright). Bump both together.
FROM mcr.microsoft.com/playwright/java:v1.65.1-noble

# The browsers come with the image (in /ms-playwright): never download at runtime.
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1 \
    PLAYWRIGHT_BROWSERS_PATH=/ms-playwright

WORKDIR /app
# Owned by the app's user, and the jar copied with that owner: a chown after the
# COPY would store the jar a second time in its own layer.
RUN chown pwuser:pwuser /app

COPY --chown=pwuser:pwuser ./build/libs/renderer-all.jar renderer-all.jar

# The image's non-root user; the Playwright driver unpacks itself to /tmp.
USER pwuser

# Cloud Run will inject PORT env var (defaults to 8080)
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "renderer-all.jar"]
