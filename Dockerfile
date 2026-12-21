FROM eclipse-temurin:21-jre

WORKDIR /app

COPY target/continuum-3.0.0-SNAPSHOT.jar app.jar

EXPOSE 8081

ENTRYPOINT ["java", "-jar", "app.jar"]