FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml ./
COPY backend/pom.xml backend/pom.xml
RUN mvn -f backend/pom.xml dependency:go-offline -B
COPY backend/src backend/src
RUN mvn -f backend/pom.xml package -DskipTests -B

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
RUN addgroup -S tumsda && adduser -S tumsda -G tumsda
COPY --from=build /app/backend/target/tdcmis-api-0.1.0-SNAPSHOT.jar app.jar
RUN mkdir -p /app/data/documents && chown -R tumsda:tumsda /app
USER tumsda
EXPOSE 8080
ENV TUMSDA_API_ADDRESS=0.0.0.0 \
    TUMSDA_DOCUMENTS_DIRECTORY=/app/data/documents \
    JAVA_TOOL_OPTIONS="-Xmx350m -Xms128m -XX:+UseSerialGC"
ENTRYPOINT ["sh", "-c", "export TUMSDA_API_PORT=${PORT:-8080}; exec java -jar /app/app.jar"]
