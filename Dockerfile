FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY src ./src
RUN mkdir -p classes && javac -encoding UTF-8 -d classes src/main/java/stylscan/*.java && jar --create --file stylscan.jar --main-class stylscan.Main -C classes . -C src/main/resources .
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/stylscan.jar ./stylscan.jar
ENV JAVA_TOOL_OPTIONS="-Djava.awt.headless=true"
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/stylscan.jar"]
