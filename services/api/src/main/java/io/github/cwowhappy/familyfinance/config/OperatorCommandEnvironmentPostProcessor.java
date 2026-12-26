package io.github.cwowhappy.familyfinance.config;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * 运维命令的安静模式（决策 07）：{@code app.command} 非空时，把标准输出留给命令的结果——关掉启动的横幅， 关掉日志（{@code
 * logging.level.root=OFF}）。
 *
 * <p>标准输出的格式是硬约定（计划评审 P-16）：恰好两行，“用户名：”和“临时密码：”各一行， 持续集成和端到端测试靠第二行取临时密码。横幅和日志不关掉的话，运维命令的输出前面多出几十行，
 * 按行取值就取错了。失败时也是干净的：说明由命令的入口打到标准错误，标准输出空着。
 *
 * <p>在 {@code META-INF/spring.factories} 里注册：配置文件读进来之后执行，属性加在最前面，压过配置文件和启动参数。 用日志的级别而不是输出目标，是因为
 * logback 的配置文件只在第一次初始化时解析（同一个 JVM 里再起上下文不会重解析）， 而级别每次启动都会按环境重新应用——测试里再起的命令上下文因此也安静。
 */
public class OperatorCommandEnvironmentPostProcessor implements EnvironmentPostProcessor {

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
    quietMode.put("logging.level.root", "OFF");
    environment
        .getPropertySources()
        .addFirst(new MapPropertySource("operatorCommandQuietMode", quietMode));
  }
}
