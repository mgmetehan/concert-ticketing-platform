# syntax=docker/dockerfile:1.7
# Tek parametreli multi-stage Dockerfile: --build-arg MODULE=<gradle modülü>. Her modül aynı build aşamasını paylaşır
# (BuildKit tüm bootJar'ları bir kez derler), yalnızca son imaj modüle özgüdür.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY . .
# Gradle cache'i ayrı bir BuildKit cache mount'u: imaja girmez, derlemeler arasında korunur
RUN --mount=type=cache,target=/root/.gradle ./gradlew bootJar -x test --no-daemon --console=plain

FROM build AS extract
ARG MODULE
RUN java -Djarmode=tools -jar "${MODULE}/build/libs/${MODULE}-0.0.1-SNAPSHOT.jar" \
    extract --layers --launcher --destination /out

# Katmanlar değişim sıklığına göre sıralı: bağımlılıklar nadir, uygulama sık değişir
FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 app
WORKDIR /app
COPY --from=extract /out/dependencies/ ./
COPY --from=extract /out/spring-boot-loader/ ./
COPY --from=extract /out/snapshot-dependencies/ ./
COPY --from=extract /out/application/ ./
USER app
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC"
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
