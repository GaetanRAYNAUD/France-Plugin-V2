# Tile server image (roadmap 10.2).
#   docker build -t france-plugin-server France-Plugin-Server
#   docker run -p 7070:7070 -v <data folder>:/data france-plugin-server
# The data folder is DATA_PATH: the BD TOPO GeoPackages, climate_stations.csv, geology.json and the
# optional charm50.gpkg and detail_hydrographique.gpkg (see docs/architecture.md). The cache is
# written in its cache/ folder.

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src src
RUN mvn -q -B package

FROM eclipse-temurin:25-jre
WORKDIR /app
COPY --from=build /build/target/france-plugin-server.jar .
ENV DATA_PATH=/data
VOLUME /data
EXPOSE 7070
ENTRYPOINT ["java", "-jar", "france-plugin-server.jar"]
