FROM eclipse-temurin:17-jre-alpine
# CVE-2026-109908: update the font parser within the current Alpine release.
RUN apk upgrade --no-cache libfontenc
WORKDIR /app
COPY docker-artifacts/eatzy-communication-service.jar app.jar
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "app.jar"]
