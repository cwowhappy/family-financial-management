package io.github.cwowhappy.familyfinance.config;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.SystemEnvironmentPropertySource;

/**
 * 运维命令的安静模式（决策 07）：{@code app.command} 非空时，把标准输出留给命令的结果——关掉启动的横幅， 关掉日志。
 *
 * <p>标准输出的格式是硬约定（计划评审 P-16）：恰好两行，“用户名：”和“临时密码：”各一行， 持续集成和端到端测试靠第二行取临时密码。横幅和日志不关掉的话，运维命令的输出前面多出几十行，
 * 按行取值就取错了。失败时也是干净的：说明由命令的入口打到标准错误，标准输出空着。
 *
 * <p>关日志不能只关根记录器：根记录器的级别管不住自己配了级别的记录器，而任意生效的属性来源——
 * 配置文件、命令行参数、环境变量——都可能给某个记录器配过级别（本机开发就是这样：application-local.yml 给整个应用包配了 DEBUG，真实 jar 上安静模式失效多印了 5
 * 行）。所以这里把环境里所有 {@code logging.level.<记录器>} 形式的属性都覆盖成 OFF；环境变量形式（{@code LOGGING_LEVEL_…}）的键按 Spring
 * 的换算规则（小写、下划线换成点） 换出记录器的名字一起覆盖——Spring Boot 4.1.4（2026-12 核对）不把 {@code LOGGING_LEVEL_…} 绑成日志级别，
 * 但换算的覆盖留着，框架哪天恢复了这个写法，安静模式也压得住。覆盖项加在最前面的属性源里，压过其他来源。 由此有走不到的角落：不可枚举的属性源扫不到键（本项目用到的来源都可枚举）；
 * 名字里带连字符的记录器没法用环境变量的写法指到（下划线分不开点和连字符，Spring 自己的换算也是这样）， 要关它就写进配置文件或命令行参数。
 *
 * <p>在 {@code META-INF/spring.factories} 里注册：配置文件读进来之后执行，属性加在最前面，压过配置文件和启动参数。 用日志的级别而不是输出目标，是因为
 * logback 的配置文件只在第一次初始化时解析（同一个 JVM 里再起上下文不会重解析）， 而级别每次启动都会按环境重新应用——测试里再起的命令上下文因此也安静。
 */
public class OperatorCommandEnvironmentPostProcessor implements EnvironmentPostProcessor {

  /** 日志级别属性的前缀：后面跟记录器的名字。 */
  private static final String LOGGING_LEVEL_PREFIX = "logging.level.";

  /** 环境变量形式的日志级别属性的前缀。 */
  private static final String ENVIRONMENT_LOGGING_LEVEL_PREFIX = "LOGGING_LEVEL_";

  @Override
  public void postProcessEnvironment(
      ConfigurableEnvironment environment, SpringApplication application) {
    String command = environment.getProperty("app.command");
    if (command == null || command.isBlank()) {
      // 普通启动：横幅、日志照旧（ACC-I54）
      return;
    }
    Map<String, Object> quietMode = new LinkedHashMap<>();
    quietMode.put("spring.main.banner-mode", "off");
    // 根记录器兜底；别的来源给具体记录器配过的级别，逐个压成 OFF
    quietMode.put(LOGGING_LEVEL_PREFIX + "root", "OFF");
    collectConfiguredLoggerLevels(environment, quietMode);
    environment
        .getPropertySources()
        .addFirst(new MapPropertySource("operatorCommandQuietMode", quietMode));
  }

  /**
   * 找出所有属性来源里配过级别的记录器，收集进安静模式的覆盖项：{@code logging.level.…} 形式的键原样覆盖； 环境变量属性源里的 {@code
   * LOGGING_LEVEL_…} 按键名换算出记录器的名字再覆盖（和 Spring 把记录器的名字换算成环境变量名是同一条规则：小写、下划线换成点）。
   */
  private void collectConfiguredLoggerLevels(
      ConfigurableEnvironment environment, Map<String, Object> quietMode) {
    for (PropertySource<?> source : environment.getPropertySources()) {
      if (!(source instanceof EnumerablePropertySource<?> enumerable)) {
        // 拿不到键的属性源扫不了；本项目用到的来源（配置文件、命令行参数、系统属性、环境变量）都可枚举
        continue;
      }
      for (String name : enumerable.getPropertyNames()) {
        if (name.startsWith(LOGGING_LEVEL_PREFIX)) {
          quietMode.put(name, "OFF");
        } else if (source instanceof SystemEnvironmentPropertySource
            && name.startsWith(ENVIRONMENT_LOGGING_LEVEL_PREFIX)) {
          String logger =
              name.substring(ENVIRONMENT_LOGGING_LEVEL_PREFIX.length())
                  .toLowerCase(Locale.ROOT)
                  .replace('_', '.');
          quietMode.put(LOGGING_LEVEL_PREFIX + logger, "OFF");
        }
      }
    }
  }
}
