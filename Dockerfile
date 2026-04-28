FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /workspace

COPY mobility-common ./mobility-common
RUN mvn -f mobility-common/pom.xml -B -Dmaven.test.skip=true clean install

COPY email-service ./email-service
RUN mvn -f email-service/pom.xml -B -Dmaven.test.skip=true clean package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=builder /workspace/email-service/target/*.jar app.jar
EXPOSE 8083
ENTRYPOINT ["java","-jar","/app/app.jar"]