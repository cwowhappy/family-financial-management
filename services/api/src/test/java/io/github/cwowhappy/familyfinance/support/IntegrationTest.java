package io.github.cwowhappy.familyfinance.support;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

/**
 * 集成测试：把整个服务真正启动起来，连上一个真实的 PostgreSQL。
 *
 * <p>用 test 配置，和测试环境一致。除了正式的迁移，还加载只在测试里用的迁移（{@code db/migration/test}）。
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Documented
@Inherited
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@TestPropertySource(
    properties = {
      "spring.flyway.locations=classpath:db/migration,classpath:db/migration/test",
      // 注册的邀请码（app.registration.invite-code 在 test 配置下没有默认值，设计 5.1 节）
      "app.registration.invite-code=test-invite",
      // 字段加密的主密钥（app.security.field-encryption.key 在 test 配置下没有默认值，设计 5.2 节；值是公开的假密钥）
      "app.security.field-encryption.key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY="
    })
public @interface IntegrationTest {}
