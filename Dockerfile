# ShelfLife API image. Built by docker-compose.yml; see the README.

# Build stage: compile with the Maven wrapper. Tests run in CI (they need Docker for Testcontainers), not here.
FROM eclipse-temurin:17-jdk AS build
# The Maven wrapper needs unzip to unpack Maven, and the JDK image doesn't ship it.
RUN apt-get update && apt-get install -y --no-install-recommends unzip && rm -rf /var/lib/apt/lists/*
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q package -DskipTests && cp target/shelf-life-api-*.jar app.jar

# Run stage: JRE only, non-root user.
FROM eclipse-temurin:17-jre
RUN useradd --system --uid 10001 --no-create-home shelflife
WORKDIR /app
COPY --from=build /src/app.jar app.jar
USER shelflife
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
