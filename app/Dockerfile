FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -ntp package

FROM eclipse-temurin:21-jdk-alpine AS jre
RUN jlink --add-modules java.desktop,java.instrument,java.management,java.naming,java.net.http,java.security.jgss,java.sql,jdk.crypto.ec,jdk.management,jdk.unsupported \
    --strip-debug --no-man-pages --no-header-files --compress=2 --output /jre

FROM alpine:3.22
RUN apk add --no-cache libgcc libstdc++
WORKDIR /app
COPY --from=jre /jre /opt/java
COPY --from=build /build/target/sentiment-api.jar app.jar
USER 10001:10001
EXPOSE 8080 8081
ENTRYPOINT ["/opt/java/bin/java", "-Xms32m", "-Xmx128m", "-XX:+UseSerialGC", "-jar", "app.jar"]
