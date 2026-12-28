package io.github.cwowhappy.familyfinance.family;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 同一个用户并发创建家庭（FAM-I11，BR-01；决策 03）：应用服务的先查拦不住并发的两个请求， 由 {@code ux_family_memberships_active_user}
 * 兜底——撞了约束翻成 422 {@code ACC_ALREADY_IN_FAMILY}， 不是 500（照 {@code RegistrationIntegrationTest} 里
 * ACC-I58 的并发写法）。 并发的两个请求各走完整的过滤链，用例自己造数据。
 */
@IntegrationTest
class FamilyCreateConcurrencyIntegrationTest extends AbstractIntegrationTest {

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @Test
  @DisplayName("同一个用户并发创建家庭：恰好一个 201，另一个 422 ACC_ALREADY_IN_FAMILY，库里只有一个家庭、一条成员关系（FAM-I11）")
  void concurrentCreatesYieldOneCreated() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famrace" + suffix());
    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> create =
        () -> {
          barrier.await(5, TimeUnit.SECONDS);
          return http.postJson("/api/v1/families", zhang.token(), Map.of("name", "张家"));
        };
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<HttpResponse<String>> first = executor.submit(create);
      Future<HttpResponse<String>> second = executor.submit(create);

      HttpResponse<String> one = first.get(30, TimeUnit.SECONDS);
      HttpResponse<String> other = second.get(30, TimeUnit.SECONDS);

      assertThat(List.of(one.statusCode(), other.statusCode())).containsExactlyInAnyOrder(201, 422);
      HttpResponse<String> rejected = one.statusCode() == 422 ? one : other;
      assertThat(errorCodeOf(rejected)).isEqualTo("ACC_ALREADY_IN_FAMILY");
      // 库里只有一个家庭、一条成员关系（输的那次整个事务回滚，不留下半截数据）
      assertThat(countBy("families", "created_by", zhang.userId())).isEqualTo(1);
      assertThat(countBy("family_memberships", "user_id", zhang.userId())).isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }
  }

  /** 响应正文里的错误码（并发用例只看它）。 */
  private String errorCodeOf(HttpResponse<String> response) throws Exception {
    return objectMapper
        .readValue(response.body(), new TypeReference<Map<String, Object>>() {})
        .get("code")
        .toString();
  }

  /** 一张业务表里某个列等于给定标识的行数。 */
  private int countBy(String table, String column, UUID value) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM " + table + " WHERE " + column + " = ?::uuid",
            Integer.class,
            value.toString());
    return count == null ? 0 : count;
  }
}
