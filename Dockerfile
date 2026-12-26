# syntax=docker/dockerfile:1
ARG NODE_VERSION=24
ARG JAVA_VERSION=25

FROM node:${NODE_VERSION}-alpine AS frontend
WORKDIR /src
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM eclipse-temurin:${JAVA_VERSION}-jdk-alpine AS backend
WORKDIR /src
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -ntp dependency:go-offline
COPY backend/src src
COPY --from=frontend /src/dist src/main/resources/static
# الاختبارات تعمل في الـ pipeline قبل هذه الخطوة
RUN ./mvnw -B -ntp package -DskipTests && cp target/*.jar /app.jar

FROM eclipse-temurin:${JAVA_VERSION}-jre-alpine
# pg_dump للنسخ الاحتياطي، وpg_restore للاستعادة. رقمه لا يقل عن رقم postgres في compose.yaml
RUN apk add --no-cache tzdata postgresql18-client && adduser -D -u 10001 app && mkdir -p /data/images /data/backups && chmod 700 /data/backups && chown -R app /data
ENV TZ=Asia/Amman JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70"
WORKDIR /app
COPY --from=backend /app.jar app.jar
# إصلاحات Alpine الأمنية التي لم تصل بعد إلى الصورة الأساسية. بعد نسخ التطبيق، حتى لا تبقى في الـ cache مع كود جديد
RUN apk upgrade --no-cache
# docker compose exec app reset-admin <username>
# docker compose exec app restore <file>
COPY --chmod=755 backend/docker/reset-admin backend/docker/restore /usr/local/bin/
USER app
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
