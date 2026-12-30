# Build the jar, then run it on a slim Java 21 runtime.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:21-jre
# Filled in by the Jenkinsfile; shown by GET /actuator/version and as image labels (docker inspect).
ARG APP_VERSION=unknown
ARG APP_BUILD=unknown
ARG APP_COMMIT=unknown
ARG APP_IMAGE=unknown
LABEL org.opencontainers.image.title="qc-backend" \
      org.opencontainers.image.version="${APP_VERSION}" \
      org.opencontainers.image.revision="${APP_COMMIT}" \
      org.opencontainers.image.source="https://github.com/sai4rall/mill-qc-be"
ENV APP_BUILD=${APP_BUILD} APP_COMMIT=${APP_COMMIT} APP_IMAGE=${APP_IMAGE}
WORKDIR /app
COPY --from=build /src/target/*.jar app.jar
ENV TZ=Asia/Kolkata
EXPOSE 3002
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
