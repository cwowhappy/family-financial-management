package io.github.cwowhappy.familyfinance.account.domain;

/**
 * 口令散列的端口：散列和校验的具体做法在基础设施层（设计 1.2 节，安全设计 3.3）。
 *
 * <p>散列一次要几十毫秒，调用方应把散列和校验放在事务外面（代码规范 3.8 第 4 条）。
 */
public interface PasswordHashGateway {

  /** 散列一个口令，返回 PHC 格式的字符串（带盐，每次散列的结果都不同）。 */
  String hash(String raw);

  /** 校验口令和散列值是否匹配。 */
  boolean matches(String raw, String encoded);
}
