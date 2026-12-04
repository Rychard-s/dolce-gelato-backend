# Etapa 1: compila el .jar (sin tests: contextLoads necesita MySQL)
FROM eclipse-temurin:17-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN sh mvnw -q dependency:go-offline
COPY src src
RUN sh mvnw -q package -DskipTests

# Etapa 2: solo el JRE y el .jar
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8080
# Hora de Lima: pedidos, cierres y reportes usan LocalDateTime.now(); el contenedor viene en UTC
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-Duser.timezone=America/Lima", "-jar", "app.jar"]
