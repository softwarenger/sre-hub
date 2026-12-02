# ---- Build ----
# Docker Hub aynasi: OpenShift build'lerinde indirme limitine takilmaz
FROM mirror.gcr.io/library/maven:3.9-eclipse-temurin-17 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# ---- Runtime ----
# Red Hat UBI imaji: OpenShift'in "restricted" SCC'si ile (rastgele UID) sorunsuz calisir
FROM registry.access.redhat.com/ubi9/openjdk-17-runtime:latest
COPY --from=build /src/target/sre-hub.jar /deployments/sre-hub.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/deployments/sre-hub.jar"]
