# The repository root is the build context; Maven stages the sibling Vue application.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
ENV npm_config_replace_registry_host=always
COPY edu_project/pom.xml edu_project/pom.xml
COPY edu_project/src/main edu_project/src/main
COPY edu_project/src/build edu_project/src/build
COPY edu_project_vue/ edu_project_vue/
RUN mvn -B -ntp -f edu_project/pom.xml package -DskipTests

FROM eclipse-temurin:21-jre
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd -g 1001 campus && useradd -u 1001 -g campus -m -s /usr/sbin/nologin campus \
    && mkdir -p /app/data /app/logs /app/uploads && chown -R campus:campus /app
WORKDIR /app
COPY --from=build /build/edu_project/target/campus-circle.jar /app/campus-circle.jar
ENV SPRING_PROFILES_ACTIVE=prod SERVER_PORT=8825 DB_TYPE=sqlite DB_URL_SQLITE=jdbc:sqlite:/app/data/campus_blog.db
USER campus
EXPOSE 8825
HEALTHCHECK --interval=10s --timeout=5s --start-period=60s --retries=3 \
    CMD curl --noproxy '*' -fsS --max-time 4 "http://127.0.0.1:${SERVER_PORT}/actuator/health" >/dev/null || exit 1
ENTRYPOINT ["java", "-jar", "/app/campus-circle.jar"]
