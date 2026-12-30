# Image du backend FACM01 (Spring Boot 3.3 / Java 17), construite en deux étapes :
# 1) compilation Maven, 2) exécution sur un JRE léger, sans le code source ni Maven.

FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /src
# Dépendances d'abord : cette couche reste en cache tant que pom.xml ne change pas.
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN addgroup -S onip && adduser -S onip -G onip
# Dossier des APK importés depuis les Paramètres (volume en production, cf. deploy/docker-compose.prod.yml).
RUN mkdir -p /storage/applications/apk && chown -R onip:onip /storage
ENV APK_DIR=/storage/applications/apk
COPY --from=build /src/target/facm01-backend.jar app.jar
USER onip
EXPOSE 8080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75" \
    TZ=Africa/Kinshasa
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
