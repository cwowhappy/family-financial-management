# 接口服务的镜像。在容器里完成构建，本机只需要 Docker。
# 分两步：构建用的 JDK、Gradle 和源码都不进最终的镜像（安全设计 12 章）。
#
#   docker build -t family-finance-api -f services/api/Dockerfile services/api
#
# 构建上下文是 services/api 目录。

# syntax=docker/dockerfile:1

# ---- 第一步：构建 ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Gradle 的包装器单独成一层：包装器的版本变了才重新下载 Gradle
COPY gradlew ./
COPY gradle/wrapper/ ./gradle/wrapper/
RUN ./gradlew --version

COPY . .
# 在容器里不启动常驻的进程，构建完就退出
RUN ./gradlew --no-daemon bootJar

# ---- 第二步：运行 ----
FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app

# 用专门的普通用户运行，不用 root（安全设计 12 章）
RUN groupadd --system app && useradd --system --gid app --home-dir /app --shell /usr/sbin/nologin app

COPY --from=build --chown=app:app /workspace/build/libs/family-finance-api.jar app.jar

# 镜像缺省按 test 配置启动：裸跑镜像时 REGISTRATION_INVITE_CODE、FIELD_ENCRYPTION_KEY 这类必填的键没有默认值，
# 服务起不来并给出明确原因（决策 12，F-006 设计 5.7 节）；编排显式设置 SPRING_PROFILES_ACTIVE，不受这一行影响。
ENV SPRING_PROFILES_ACTIVE=test

USER app
EXPOSE 8080

# 内存耗尽时直接退出，由编排重新启动；比带着损坏的状态继续运行要好。
# 堆的大小等其它的参数通过环境变量 JAVA_TOOL_OPTIONS 传入。
ENTRYPOINT ["java", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
