# Build from the REPO ROOT:  docker build -f backend-api/Dockerfile -t hushhush-api .
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY backend ./backend
COPY backend-api ./backend-api
RUN mvn -q -f backend/pom.xml install -DskipTests && mvn -q -f backend-api/pom.xml package -DskipTests

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/backend-api/target/backend-api.jar app.jar
ENV PORT=8080
EXPOSE 8080
CMD ["java", "-jar", "app.jar"]
