package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import org.springframework.stereotype.Service;

/**
 * 运维命令重置密码的编排（FS-ACC-01 找回密码第 11 步，决策 07）。
 *
 * <p>编排服务不加事务（全局约束的分层一节）：临时密码的生成和散列在事务外面做完（代码规范 3.8 第 4 条）， 事务的边界在 {@link
 * UserService#applyOperatorReset}——重置、撤销全部会话、审计“运维命令重置密码”在同一个事务里。
 *
 * <p>返回的临时密码明文只给运维命令打印（决策 07），不写日志、不落库。
 */
@Service
public class PasswordResetService {

  /** 生成临时密码用的随机数：{@code nextInt} 线程安全，整个应用共用一个。 */
  private final SecureRandom random = new SecureRandom();

  private final TempPasswordGenerator tempPasswords = new TempPasswordGenerator();

  private final PasswordHashGateway passwordHash;

  private final UserRepository users;

  private final UserService userService;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  PasswordResetService(
      PasswordHashGateway passwordHash,
      UserRepository users,
      UserService userService,
      Clock clock) {
    this.passwordHash = passwordHash;
    this.users = users;
    this.userService = userService;
    this.clock = clock;
  }

  /**
   * 重置用户的密码：找到用户，生成并散列临时密码，交给 {@link UserService#applyOperatorReset} 落库。
   *
   * <p>用户名不存在或格式不合法时抛 {@link IllegalArgumentException}，说明由运维命令的入口打到标准错误（ACC-I53）。
   *
   * @param username 运维命令参数里的用户名，不区分大小写
   * @return 临时密码的明文，只给运维命令打印
   */
  public String reset(String username) {
    Username normalized = Username.of(username);
    User user =
        users
            .findByUsername(normalized)
            .orElseThrow(() -> new IllegalArgumentException("用户不存在：" + username));
    String tempPassword = tempPasswords.generate(random);
    String tempPasswordHash = passwordHash.hash(tempPassword);
    userService.applyOperatorReset(user.getId(), tempPasswordHash, Instant.now(clock));
    return tempPassword;
  }
}
