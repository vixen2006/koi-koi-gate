FROM node:22-alpine AS game-build
WORKDIR /workspace/game
COPY game/package.json game/package-lock.json ./
RUN npm ci
COPY game/index.html game/vite.config.ts game/tsconfig.json ./
COPY game/src src
RUN npm run build

FROM node:22-alpine AS dashboard-build
WORKDIR /workspace/dashboard
COPY dashboard/package.json dashboard/package-lock.json ./
RUN npm ci
COPY dashboard/index.html dashboard/vite.config.ts dashboard/tsconfig.json ./
COPY dashboard/src src
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace
COPY pom.xml .
COPY gateway/pom.xml gateway/pom.xml
COPY demo-api/pom.xml demo-api/pom.xml
COPY gateway/src gateway/src
COPY --from=game-build /workspace/gateway/src/main/resources/static/_koi gateway/src/main/resources/static/_koi
COPY --from=dashboard-build /workspace/gateway/src/main/resources/static/dashboard gateway/src/main/resources/static/dashboard
RUN mvn -B -pl gateway -am -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /workspace/gateway/target/koi-koi-gateway.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
