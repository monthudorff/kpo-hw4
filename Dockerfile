FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /project
COPY pom.xml .
RUN mvn -B -q dependency:copy-dependencies -DincludeScope=runtime
COPY src src
RUN mvn -B -q test

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /project/target/dependency lib
COPY --from=build /project/target/classes classes
ENTRYPOINT ["java", "-cp", "classes:lib/*"]
