package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.application.PasswordResetService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ExitCodeGenerator;
import org.springframework.stereotype.Component;

/**
 * 运维命令的入口（决策 07）：由启动参数 {@code app.command} 触发，不启动 Web 服务器（{@code web-application-type}
 * 由执行命令时的参数指定）。
 *
 * <p>执行方式：{@code java -jar app.jar --spring.main.web-application-type=none
 * --app.command=reset-password --app.command.username=…}。命令是 {@code reset-password} 时调 {@link
 * PasswordResetService}， 把临时密码打印到标准输出——恰好两行：“用户名：<用户名>”和“临时密码：<明文>”， 冒号是全角的， 持续集成和端到端测试靠第二行取值（计划评审
 * P-16）。标准输出里没有别的内容：横幅和日志由 {@code OperatorCommandEnvironmentPostProcessor} 挪走。
 *
 * <p>用户名不存在或格式不合法时把说明打到标准错误，退出码非 0（ACC-I53）；别的命令值抛 {@link IllegalArgumentException}，
 * 由启动类把说明打到标准错误并以 1 退出。
 */
@Component
public class OperatorCommandRunner implements ApplicationRunner, ExitCodeGenerator {

  /** 重置密码的命令名。 */
  static final String RESET_PASSWORD = "reset-password";

  /** 标准输出的第一行，全角冒号（P-16）。 */
  private static final String USERNAME_LINE_PREFIX = "用户名：";

  /** 标准输出的第二行，全角冒号（P-16）。 */
  private static final String TEMP_PASSWORD_LINE_PREFIX = "临时密码：";

  /** 预期内的失败（用户名不存在）：说明已经在标准错误里，以这个退出码退出（ACC-I53）。 */
  private static final int EXIT_FAILURE = 1;

  private final PasswordResetService passwordResetService;

  /** 启动参数里的命令名：空串表示普通启动。 */
  private final String command;

  /** 启动参数里的用户名。 */
  private final String username;

  /** 进程的退出码：命令失败时非 0。 */
  private int exitCode;

  OperatorCommandRunner(
      PasswordResetService passwordResetService,
      @Value("${app.command}") String command,
      @Value("${app.command.username}") String username) {
    this.passwordResetService = passwordResetService;
    this.command = command;
    this.username = username;
  }

  @Override
  public void run(ApplicationArguments args) {
    if (command.isBlank()) {
      // 普通启动：什么都不做（ACC-I54）
      return;
    }
    if (!RESET_PASSWORD.equals(command)) {
      throw new IllegalArgumentException("不支持的运维命令：" + command);
    }
    String tempPassword;
    try {
      tempPassword = passwordResetService.reset(username);
    } catch (IllegalArgumentException e) {
      // 用户名不存在或格式不合法：说明打到标准错误，退出码非 0（ACC-I53）
      System.err.println(e.getMessage());
      exitCode = EXIT_FAILURE;
      return;
    }
    System.out.println(USERNAME_LINE_PREFIX + username);
    System.out.println(TEMP_PASSWORD_LINE_PREFIX + tempPassword);
  }

  @Override
  public int getExitCode() {
    return exitCode;
  }
}
