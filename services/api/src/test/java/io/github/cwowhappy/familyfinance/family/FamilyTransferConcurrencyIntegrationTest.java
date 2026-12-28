package io.github.cwowhappy.familyfinance.family;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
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
 * 两个转让管理员的请求并发（FAM-I38，验收 21；决策 01）：{@code FamilyService.transferAdmin} 先 {@code findForUpdate}
 * 锁住家庭的行，两个请求串行——后到的那个到的时候 zhang 已不是管理员， 403。状态正常的成员里管理员始终恰好一位。 并发的两个请求各走完整的过滤链，写法照 {@code
 * RegistrationIntegrationTest} 里 ACC-I58 （和 {@code FamilyCreateConcurrencyIntegrationTest} 一样）。
 */
@IntegrationTest
class FamilyTransferConcurrencyIntegrationTest extends AbstractIntegrationTest {

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @Test
  @DisplayName("两个转让并发：恰好一个 200、另一个 403 FORBIDDEN，状态正常的成员里管理员恰好一位（FAM-I38）")
  void concurrentTransfersYieldOneSuccess() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("famtrace" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("famtracel" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    TestAccounts.TestAccount wang = testAccounts.create("famtracew" + suffix());
    UUID wangMembershipId = testFamilies.addMember(familyId, wang.userId());
    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> toLi =
        () -> {
          barrier.await(5, TimeUnit.SECONDS);
          return http.putJson(
              "/api/v1/families/current/admin",
              zhang.token(),
              Map.of("membershipId", liMembershipId));
        };
    Callable<HttpResponse<String>> toWang =
        () -> {
          barrier.await(5, TimeUnit.SECONDS);
          return http.putJson(
              "/api/v1/families/current/admin",
              zhang.token(),
              Map.of("membershipId", wangMembershipId));
        };
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<HttpResponse<String>> first = executor.submit(toLi);
      Future<HttpResponse<String>> second = executor.submit(toWang);

      HttpResponse<String> one = first.get(30, TimeUnit.SECONDS);
      HttpResponse<String> other = second.get(30, TimeUnit.SECONDS);

      assertThat(List.of(one.statusCode(), other.statusCode())).containsExactlyInAnyOrder(200, 403);
      HttpResponse<String> rejected = one.statusCode() == 403 ? one : other;
      assertThat(errorCodeOf(rejected)).isEqualTo("FORBIDDEN");
      // 状态正常的成员里管理员恰好一位，是 li、wang 中的一个；zhang 是成员
      Integer adminCount =
          jdbcTemplate.queryForObject(
              "SELECT count(*) FROM family_memberships WHERE family_id = ?::uuid"
                  + " AND status = 'ACTIVE' AND role = 'ADMIN'",
              Integer.class,
              familyId.toString());
      assertThat(adminCount).isEqualTo(1);
      String adminMembershipId =
          jdbcTemplate.queryForObject(
              "SELECT id FROM family_memberships WHERE family_id = ?::uuid"
                  + " AND status = 'ACTIVE' AND role = 'ADMIN'",
              String.class,
              familyId.toString());
      assertThat(adminMembershipId)
          .as("管理员是 li、wang 中的一个")
          .isIn(liMembershipId.toString(), wangMembershipId.toString());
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
}
