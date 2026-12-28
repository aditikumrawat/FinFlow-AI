FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml .
COPY services services
RUN mvn -q -B -pl services/ledger-service -am package -DskipTests

FROM eclipse-temurin:25-jre
COPY --from=build /src/services/ledger-service/target/app.jar /app.jar
USER 1000
ENTRYPOINT ["java","-jar","/app.jar"]
