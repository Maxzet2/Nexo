FROM bellsoft/liberica-runtime-container:jdk-25-glibc AS build
RUN apk add --no-cache libstdc++
WORKDIR /app
COPY gradlew gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle/ ./gradle/
COPY client/build.gradle.kts ./client/build.gradle.kts
COPY server/ ./server/
RUN chmod +x gradlew
RUN --mount=type=cache,id=nexo-gradle,target=/root/.gradle,sharing=locked ./gradlew :inference-service:installDist --no-daemon

FROM bellsoft/liberica-runtime-container:jre-25-slim-glibc
COPY --from=build /usr/lib/libstdc++.so.6* /usr/lib/libgcc_s.so.1 /usr/lib/
WORKDIR /app
COPY --from=build /app/server/inference-service/build/install/inference-service/ ./
EXPOSE 50051
ENTRYPOINT ["/app/bin/inference-service"]
