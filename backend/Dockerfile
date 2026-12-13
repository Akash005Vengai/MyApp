FROM eclipse-temurin:21.0.13.1_2-jdk-jammy AS build
WORKDIR /build
RUN apt-get update && apt-get install --no-install-recommends -y curl && rm -rf /var/lib/apt/lists/*
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src src
RUN ./mvnw --batch-mode --no-transfer-progress -DskipTests package

FROM eclipse-temurin:21.0.13.1_2-jre-jammy
WORKDIR /opt/lifeos
COPY --from=build /build/target/lifeos-backend-0.1.0-SNAPSHOT.jar app.jar
COPY --chmod=755 healthcheck healthcheck
USER 10001:10001
ENTRYPOINT ["java", "-jar", "/opt/lifeos/app.jar"]
