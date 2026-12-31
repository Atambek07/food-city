# Сборка: Maven + JDK 21. Сначала только pom.xml — слой с зависимостями кэшируется, пока pom не менялся
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src src
RUN mvn -B -q -DskipTests package \
    && cp target/*.jar app.jar \
    # jar → слои Spring Boot: зависимости, загрузчик, snapshot-зависимости, наш код (ЛР 9, задание 1)
    && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted

# Запуск: только JRE 21. Слои от редко меняющихся к частым: после правки одного класса Docker пересобирает
# только последний слой (application), зависимости берутся из кэша
FROM eclipse-temurin:21-jre
# Не root: уязвимость в приложении не даст прав на весь контейнер. uid 10001 — владелец тома /app/files
RUN groupadd --system --gid 10001 app && useradd --system --uid 10001 --gid app app \
    && mkdir -p /app/files && chown app:app /app/files
WORKDIR /app
COPY --from=build /app/extracted/dependencies/ ./
COPY --from=build /app/extracted/spring-boot-loader/ ./
COPY --from=build /app/extracted/snapshot-dependencies/ ./
COPY --from=build /app/extracted/application/ ./
USER app
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
