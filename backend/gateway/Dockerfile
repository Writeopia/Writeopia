FROM amazoncorretto:21-alpine3.22

# Java2D needs fontconfig and a font to draw text: the equations are rendered with JLaTeXMath
# when the gateway serves the cloud AI routes.
RUN apk add --no-cache fontconfig ttf-dejavu

# Create non-root user for security
RUN addgroup -g 1001 appgroup && \
    adduser -u 1001 -G appgroup -s /bin/false -D appuser

WORKDIR /app
# Owned by the app's user, and the jar copied with that owner: a chown after the
# COPY would store the jar a second time in its own layer.
RUN chown appuser:appgroup /app

COPY --chown=appuser:appgroup ./build/libs/gateway-all.jar gateway-all.jar

USER appuser

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "gateway-all.jar"]
