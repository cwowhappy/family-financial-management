package io.github.cwowhappy.familyfinance.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * {@link OperatorCommandEnvironmentPostProcessor} 的单元测试：不起 Spring 上下文，直接构造环境喂给后置处理器。
 *
 * <p>安静模式（决策 07）的要求是：命令模式下不管哪个属性来源给哪个日志记录器配了级别，都压成 OFF—— 根记录器、配置文件里配了级别的记录器、环境变量形式（{@code
 * LOGGING_LEVEL_…}）的级别都要管； 普通启动什么都不改（ACC-I54）。
 */
class OperatorCommandEnvironmentPostProcessorTest {

  private final OperatorCommandEnvironmentPostProcessor processor =
      new OperatorCommandEnvironmentPostProcessor();

  private final SpringApplication application = new SpringApplication();

  @Test
  @DisplayName("命令模式：根记录器和配置文件里配了级别的记录器都被压成 OFF，安静模式的属性源在最前面，原来的属性源不动")
  void commandModeSilencesRootAndConfiguredLoggers() {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "configFile",
                Map.of(
                    "app.command",
                    "reset-password",
                    "logging.level.root",
                    "WARN",
                    "logging.level.io.github.cwowhappy.familyfinance",
                    "DEBUG")));

    processor.postProcessEnvironment(environment, application);

    // 安静模式的属性源压在最前面：环境的查找结果是被压成 OFF 的值
    assertThat(environment.getPropertySources().iterator().next().getName())
        .isEqualTo("operatorCommandQuietMode");
    assertThat(environment.getProperty("logging.level.root")).isEqualTo("OFF");
    assertThat(environment.getProperty("logging.level.io.github.cwowhappy.familyfinance"))
        .isEqualTo("OFF");
    // 原来的属性源没有被改动
    assertThat(
            environment
                .getPropertySources()
                .get("configFile")
                .getProperty("logging.level.io.github.cwowhappy.familyfinance"))
        .isEqualTo("DEBUG");
  }

  @Test
  @DisplayName("命令模式：环境变量形式的日志级别（LOGGING_LEVEL_…）也压成 OFF")
  void commandModeSilencesEnvironmentVariableLevels() {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addLast(new MapPropertySource("application", Map.of("app.command", "reset-password")));
    // 和运维真的导出 LOGGING_LEVEL_…=DEBUG 时同一个属性源类型，键名映射由 Spring 的规则做
    environment
        .getPropertySources()
        .addLast(
            new SystemEnvironmentPropertySource(
                "testEnvironmentVariables",
                Map.of("LOGGING_LEVEL_IO_GITHUB_CWOWHAPPY_FAMILYFINANCE", "DEBUG")));

    processor.postProcessEnvironment(environment, application);

    // 环境按记录器的名字查级别，查到的是压成 OFF 的值（不是环境变量里的 DEBUG）
    assertThat(environment.getProperty("logging.level.io.github.cwowhappy.familyfinance"))
        .isEqualTo("OFF");
  }

  @Test
  @DisplayName("普通启动（app.command 为空串）：横幅、日志的属性一个都不改")
  void normalStartLeavesEnvironmentUntouched() {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "configFile",
                Map.of(
                    "app.command",
                    "",
                    "logging.level.root",
                    "WARN",
                    "logging.level.io.github.cwowhappy.familyfinance",
                    "DEBUG")));

    processor.postProcessEnvironment(environment, application);

    assertThat(environment.getPropertySources().contains("operatorCommandQuietMode")).isFalse();
    assertThat(environment.getProperty("logging.level.root")).isEqualTo("WARN");
    assertThat(environment.getProperty("logging.level.io.github.cwowhappy.familyfinance"))
        .isEqualTo("DEBUG");
  }

  @Test
  @DisplayName("普通启动（环境里没有 app.command 这个属性）：横幅、日志的属性一个都不改")
  void normalStartWithoutCommandPropertyLeavesEnvironmentUntouched() {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(
            new MapPropertySource(
                "configFile",
                Map.of(
                    "logging.level.root", "WARN",
                    "logging.level.io.github.cwowhappy.familyfinance", "DEBUG")));

    processor.postProcessEnvironment(environment, application);

    assertThat(environment.getPropertySources().contains("operatorCommandQuietMode")).isFalse();
    assertThat(environment.getProperty("logging.level.root")).isEqualTo("WARN");
    assertThat(environment.getProperty("logging.level.io.github.cwowhappy.familyfinance"))
        .isEqualTo("DEBUG");
  }
}
