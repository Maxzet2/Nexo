FROM bellsoft/liberica-runtime-container:jdk-25-glibc AS build
RUN apk add --no-cache libstdc++
WORKDIR /app
COPY gradlew gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle/ ./gradle/
COPY client/build.gradle.kts ./client/build.gradle.kts
COPY server/ ./server/
RUN chmod +x gradlew
RUN --mount=type=cache,id=nexo-gradle,target=/root/.gradle,sharing=locked ./gradlew :notifications-service:installDist --no-daemon

FROM bellsoft/liberica-runtime-container:jre-25-slim-glibc
WORKDIR /app
COPY --from=build /app/server/notifications-service/build/install/notifications-service/ ./
EXPOSE 50052
ENTRYPOINT ["/app/bin/notifications-service"]
