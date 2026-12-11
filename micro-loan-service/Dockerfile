# Stage 1: Build with Maven and JDK 21
FROM maven:3.9-eclipse-temurin-21-alpine AS builder
WORKDIR /workspace

COPY pom.xml ./
COPY p2p-payment-service/pom.xml p2p-payment-service/
COPY micro-loan-service/pom.xml micro-loan-service/
RUN mvn -B -pl micro-loan-service -am dependency:go-offline

COPY micro-loan-service/src micro-loan-service/src
RUN mvn -B -pl micro-loan-service -am package -DskipTests

# Stage 2: Minimal JRE 21 runtime as non-root user
FROM eclipse-temurin:21-jre-alpine AS runtime
RUN apk upgrade --no-cache \
    && addgroup -S spring \
    && adduser -S spring -G spring

WORKDIR /app
COPY --from=builder --chown=spring:spring /workspace/micro-loan-service/target/*.jar app.jar

USER spring:spring
EXPOSE 8082

ENTRYPOINT ["java", "-XX:+UseZGC", "-XX:+ZGenerational", "-XX:MaxRAMPercentage=75.0", "-jar", "app.jar"]
