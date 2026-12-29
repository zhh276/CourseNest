FROM maven:3.9.9-eclipse-temurin-21 AS build

WORKDIR /workspace/backend

COPY backend/pom.xml ./
COPY backend/docker-maven-settings.xml /root/.m2/settings.xml
COPY backend/src ./src

RUN mvn -q -DskipTests package

FROM eclipse-temurin:21-jre

WORKDIR /app

COPY --from=build /workspace/backend/target/*.jar /app/app.jar
COPY frontend /frontend

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
