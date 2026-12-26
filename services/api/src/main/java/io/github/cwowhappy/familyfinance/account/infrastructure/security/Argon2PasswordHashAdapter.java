package io.github.cwowhappy.familyfinance.account.infrastructure.security;

import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;

/**
 * 用 Spring Security 的 {@link Argon2PasswordEncoder} 实现口令的散列（T-20，Argon2id；设计 5.6 节）。
 *
 * <p>参数由 config/AccountConfig 从配置注入，以后可以调高：参数编码在 PHC 格式的散列值里，调高之后旧的散列值照样能校验。
 * 散列和校验一次要几十毫秒，调用方要放在事务外面（代码规范 3.8 第 4 条）。
 */
public class Argon2PasswordHashAdapter implements PasswordHashGateway {

  private final Argon2PasswordEncoder encoder;

  /** 用配置里的参数构造：盐的长度、散列的长度（字节），并行度、内存（KiB）、迭代次数。 */
  public Argon2PasswordHashAdapter(
      int saltLength, int hashLength, int parallelism, int memory, int iterations) {
    this.encoder =
        new Argon2PasswordEncoder(saltLength, hashLength, parallelism, memory, iterations);
  }

  /** 散列一个口令：带随机的盐，返回 PHC 格式的字符串。 */
  @Override
  public String hash(String raw) {
    return encoder.encode(raw);
  }

  /** 校验口令和散列值是否匹配，参数取自散列值里编码的那一组。 */
  @Override
  public boolean matches(String raw, String encoded) {
    return encoder.matches(raw, encoded);
  }
}
