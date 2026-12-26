package io.github.cwowhappy.familyfinance;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;

/** 接口服务的启动类。 */
@SpringBootApplication
public class FamilyFinanceApplication {

  public static void main(String[] args) {
    try {
      ConfigurableApplicationContext context =
          SpringApplication.run(FamilyFinanceApplication.class, args);
      if (isCommandMode(context.getEnvironment())) {
        // 运维命令（决策 07）：runner 的退出码就是进程的退出码（成功是 0，用户名不存在是 1）
        System.exit(SpringApplication.exit(context));
      }
    } catch (Exception e) {
      // 启动或命令失败：说明打到标准错误（连同堆栈，方便排查），以 1 退出
      e.printStackTrace();
      System.exit(1);
    }
  }

  /** 是否以运维命令启动（决策 07）：启动参数 {@code app.command} 非空。 */
  private static boolean isCommandMode(Environment environment) {
    String command = environment.getProperty("app.command");
    return command != null && !command.isBlank();
  }
}
