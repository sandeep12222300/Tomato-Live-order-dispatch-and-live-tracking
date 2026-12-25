# ── Stage 1: Build ────────────────────────────────────────────────────────────
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder

WORKDIR /workspace

# Copy POMs and Checkstyle config first to leverage Docker layer caching
COPY pom.xml ./
COPY checkstyle/checkstyle.xml checkstyle/checkstyle.xml
COPY common/pom.xml         common/pom.xml
COPY infrastructure/pom.xml infrastructure/pom.xml
COPY auth/pom.xml           auth/pom.xml
COPY customer/pom.xml       customer/pom.xml
COPY restaurant/pom.xml     restaurant/pom.xml
COPY rider/pom.xml          rider/pom.xml
COPY order/pom.xml          order/pom.xml
COPY payment/pom.xml        payment/pom.xml
COPY dispatch/pom.xml       dispatch/pom.xml
COPY tracking/pom.xml       tracking/pom.xml
COPY support/pom.xml        support/pom.xml
COPY admin/pom.xml          admin/pom.xml
COPY app/pom.xml            app/pom.xml

# Download dependencies (cached unless POMs change)
RUN mvn -B dependency:go-offline -q

# Copy source and build — skip tests here; tests run in CI
COPY . .
RUN mvn -B package -pl app -am -DskipTests -q

# Extract layered JAR using Spring Boot 3.3+ tools mode
RUN java -Djarmode=tools -jar app/target/*.jar extract --layers --launcher --destination app/target/extracted

# ── Stage 2: Runtime ──────────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime

# Non-root user for security
RUN addgroup -S tomatolive && adduser -S tomatolive -G tomatolive
USER tomatolive

WORKDIR /app

# Copy layered JAR contents in dependency-change order
COPY --from=builder /workspace/app/target/extracted/dependencies/          ./
COPY --from=builder /workspace/app/target/extracted/spring-boot-loader/    ./
COPY --from=builder /workspace/app/target/extracted/snapshot-dependencies/ ./
COPY --from=builder /workspace/app/target/extracted/application/           ./

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -qO- http://localhost:8080/actuator/health || exit 1

ENTRYPOINT ["java", \
    "-XX:+UseContainerSupport", \
    "-XX:MaxRAMPercentage=75.0", \
    "-Djava.security.egd=file:/dev/./urandom", \
    "org.springframework.boot.loader.launch.JarLauncher"]
