// 接口服务的构建脚本。约定见 standards/代码规范.md 第 3 章。

import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import org.springframework.boot.gradle.plugin.SpringBootPlugin

plugins {
    java
    checkstyle
    jacoco
    id("org.springframework.boot") version "4.1.4"
    id("com.diffplug.spotless") version "8.12.0"
}

group = "io.github.cwowhappy"
version = "0.0.1"

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

// 参数的名称写进字节码：Spring 6.1 起靠它取得 @RequestParam、@PathVariable 参数的名字
tasks.withType<JavaCompile>().configureEach {
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:deprecation"))
}

repositories {
    mavenCentral()
}

dependencies {
    // Spring Boot 的 BOM：它管理的依赖不在这里写版本号，版本随插件走
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))

    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-database-postgresql")
    // Argon2PasswordEncoder 的实现依赖它；版本不受 Spring Boot 的 BOM 管理，自己写（设计 5.6 节）
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")
    // 阿里云短信的 Java SDK（F-006 决策 09，T-21）：AliyunSmsGateway 发验证码短信用它；
    // 版本不受 Spring Boot 的 BOM 管理，自己写
    implementation("com.aliyun:dysmsapi20170525:5.1.0") {
        // 它带进来的 pull-parser 的 jar 有 javax.xml.parsers.SAXParserFactory 的服务声明，ServiceLoader
        // 选中它之后顶掉 JDK 默认的解析器，Logback 设不了 external-general-entities 这个安全 feature，
        // 整个应用的 SAX 解析（logback-spring.xml）都废。dom4j 运行时不需要它（POM 里没标 optional 的
        // 遗留附加件）。2026-12-30 实测，只排这一个；其余传递依赖（tea-xml、dom4j、jaxen 等）照留
        exclude(group = "pull-parser", module = "pull-parser")
        // credentials-java 1.0.8 的 POM 把 JaCoCo 的代理声明成 compile 依赖带进来，会打进生产 jar 的
        // lib 里；代理不属于应用的类路径（同一次修复轮排除，2026-12-30 实测）
        exclude(group = "org.jacoco", module = "org.jacoco.agent")
    }
    runtimeOnly("org.postgresql:postgresql")

    // 接口的 OpenAPI 文档，只在 local 和 test 配置下开启
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-api:3.2.0")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.boot:spring-boot-starter-security-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    // Testcontainers 2.x 把数据库模块改成了这个名字（1.x 里叫 postgresql）
    testImplementation("org.testcontainers:testcontainers-postgresql")
    testImplementation("com.tngtech.archunit:archunit-junit5:1.5.1")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

// 依赖的版本锁定（决策 10）：三个真正参与解析的配置锁住，gradle.lockfile 纳入版本管理。
// 升级依赖之后用 ./gradlew dependencies --write-locks 更新；锁文件和解析结果不一致时构建直接失败。
// activateDependencyLocking() 在 resolutionStrategy 上，dependencyLocking { } 块里没有它
configurations.matching { it.name in listOf("annotationProcessor", "compileClasspath", "runtimeClasspath") }
    .configureEach { resolutionStrategy.activateDependencyLocking() }

// 格式：google-java-format。格式以工具的结果为准。
spotless {
    java {
        googleJavaFormat("2.0.0")
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
    }
}

// 静态检查：只查格式之外的东西（没有覆盖的注解、空块、命名等）。
checkstyle {
    toolVersion = "14.5.0"
    configFile = file("config/checkstyle/checkstyle.xml")
    maxWarnings = 0
}

// 覆盖率工具的版本
jacoco {
    toolVersion = "0.8.16"
}

// 覆盖率的报告。./gradlew test jacocoTestReport 之后看 build/reports/jacoco。
// 只统计主代码：测试里的样例和故意违规的类不算。
tasks.jacocoTestReport {
    dependsOn(tasks.test)
    classDirectories.setFrom(sourceSets.main.get().output)
    sourceDirectories.setFrom(sourceSets.main.get().allSource.srcDirs)
    reports {
        xml.required = true
        html.required = true
    }
}

// 覆盖率的底线（决策 13、需求第 46 条）：整体行覆盖率不低于 90%、分支覆盖率不低于 80%，
// 领域层里计算类的分支覆盖率不低于 90% 照旧（测试规范第 2 章）。
// 没有分支的类（例如异常、错误码）不受影响。
tasks.jacocoTestCoverageVerification {
    classDirectories.setFrom(sourceSets.main.get().output)
    violationRules {
        rule {
            element = "CLASS"
            // 匹配的是类的全名（点号分隔），只认 * 和 ? 通配。写错了不会报错，只会一个类都不检查
            includes = listOf("*.domain.*")
            limit {
                counter = "BRANCH"
                value = "COVEREDRATIO"
                minimum = "0.90".toBigDecimal()
            }
        }
        rule {
            // 整体的底线（决策 13、需求第 46 条）：行 90%、分支 80%。领域层类级的分支 0.90 是上一条规则
            element = "BUNDLE"
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.90".toBigDecimal()
            }
            limit {
                counter = "BRANCH"
                value = "COVEREDRATIO"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(tasks.jacocoTestCoverageVerification)
}

springBoot {
    // 生成 META-INF/build-info.properties，健康检查接口用它输出版本号
    buildInfo()
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("failed")
        exceptionFormat = TestExceptionFormat.FULL
    }
}

// OpenAPI 的契约文件（决策 09）：只跑 OpenApiContractTest，带系统属性后它写文件而不是比对。
// 测试的工作目录是本项目目录，写出来的就是 services/api/openapi.json
tasks.register<Test>("exportOpenApi") {
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    useJUnitPlatform()
    systemProperty("app.openapi.export", "true")
    filter {
        includeTestsMatching("*.OpenApiContractTest")
    }
}

tasks.bootJar {
    archiveFileName = "family-finance-api.jar"
}
