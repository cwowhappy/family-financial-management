package io.github.cwowhappy.familyfinance.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 集成测试的公共部分：把数据源指向测试用的 PostgreSQL。 */
public abstract class AbstractIntegrationTest {

  @DynamicPropertySource
  static void postgresProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", PostgresTestSupport::jdbcUrl);
    registry.add("spring.datasource.username", PostgresTestSupport::username);
    registry.add("spring.datasource.password", PostgresTestSupport::password);
  }
}
