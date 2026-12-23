FROM eclipse-temurin:17-jre-alpine
# CVE-2026-109908: update the font parser within the current Alpine release.
RUN apk upgrade --no-cache libfontenc
WORKDIR /app
COPY docker-artifacts/eatzy-cart-service.jar app.jar
EXPOSE 8085
ENTRYPOINT ["java", "-jar", "app.jar"]
