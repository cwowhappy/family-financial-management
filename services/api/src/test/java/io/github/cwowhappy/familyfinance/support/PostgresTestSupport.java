package io.github.cwowhappy.familyfinance.support;

import org.testcontainers.postgresql.PostgreSQLContainer;

/** 测试用的 PostgreSQL：整个测试进程共用一个临时容器，测试进程结束时销毁（测试规范第 3 章第 9 条）。 */
public final class PostgresTestSupport {

  /** 和测试环境、生产环境用同一个大版本（T-06）。 */
  private static final PostgreSQLContainer POSTGRES = start();

  private PostgresTestSupport() {}

  private static PostgreSQLContainer start() {
    PostgreSQLContainer container = new PostgreSQLContainer("postgres:18-alpine");
    container.start();
    return container;
  }

  static String jdbcUrl() {
    return POSTGRES.getJdbcUrl();
  }

  static String username() {
    return POSTGRES.getUsername();
  }

  static String password() {
    return POSTGRES.getPassword();
  }
}
