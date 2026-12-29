# The database migrations as an image: run on production by the Cloud Run Job
# `writeopia-db-migrate` (WriteopiaScripts2: cloud-run-jobs.tf, .github/workflows/db-migrate.yml),
# built by publish-backend.yml with the same tag as the services.
#
# The job passes the command (info, validate, migrate, baseline) as the container args and the
# connection as FLYWAY_URL / FLYWAY_USER / FLYWAY_PASSWORD. Locally:
#   docker build -t writeopia-db-migrate backend/db
#   docker run --rm -e FLYWAY_URL=jdbc:postgresql://host.docker.internal:5432/writeopia \
#     -e FLYWAY_USER=postgres -e FLYWAY_PASSWORD=postgres writeopia-db-migrate info
FROM flyway/flyway:13.15.0-alpine

# The base image runs as root. The job only reads the SQL files and talks to the database, so
# it runs as an unprivileged user of its own (with a home, for Java's user.home).
RUN adduser -D -u 10001 migrate

COPY --chown=migrate migrations /flyway/sql

USER 10001

ENV FLYWAY_LOCATIONS=filesystem:/flyway/sql \
    FLYWAY_CLEAN_DISABLED=true \
    FLYWAY_VALIDATE_MIGRATION_NAMING=true \
    FLYWAY_BASELINE_VERSION=1 \
    FLYWAY_BASELINE_DESCRIPTION=baseline \
    FLYWAY_CONNECT_RETRIES=3

CMD ["info"]
