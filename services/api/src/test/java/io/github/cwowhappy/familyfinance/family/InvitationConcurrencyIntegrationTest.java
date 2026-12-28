package io.github.cwowhappy.familyfinance.family;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import java.net.http.HttpRequest;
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
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 接受邀请的并发（设计 1.7 节；BR-01）：两个请求各走完整的过滤链，家庭的行锁把检查和写入串起来。 用例是 INV-I31、INV-I32，见 test-cases/邀请.md 第 2.4
 * 节，写法照 {@code RegistrationIntegrationTest} 里 ACC-I58 和 {@code
 * FamilyCreateConcurrencyIntegrationTest}。 check、accept 走限流（决策 13），并发的两个请求各用自己的客户端地址。
 * 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class InvitationConcurrencyIntegrationTest extends AbstractIntegrationTest {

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
  @DisplayName("两个人并发用同一个码接受：恰好一个 200、另一个 422 ACC_INVITATION_INVALID，家庭只多一个成员（INV-I31）")
  void concurrentAcceptsOfSameCodeYieldOneJoin() throws Exception {
    // INV-I31（设计 1.7 节）
    TestAccounts.TestAccount zhang = testAccounts.create("cniz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String code = activeInvitationCode(f1);
    TestAccounts.TestAccount li = testAccounts.create("cnil" + suffix());
    TestAccounts.TestAccount wang = testAccounts.create("cniw" + suffix());

    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> accept =
        () -> {
          barrier.await(5, TimeUnit.SECONDS);
          return acceptWithNewProfile(li.token(), code, "小张" + suffix());
        };
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<HttpResponse<String>> first = executor.submit(accept);
      Future<HttpResponse<String>> second = executor.submit(accept);

      HttpResponse<String> one = first.get(30, TimeUnit.SECONDS);
      HttpResponse<String> other = second.get(30, TimeUnit.SECONDS);

      assertThat(List.of(one.statusCode(), other.statusCode())).containsExactlyInAnyOrder(200, 422);
      HttpResponse<String> rejected = one.statusCode() == 422 ? one : other;
      assertThat(errorCodeOf(rejected)).isEqualTo("ACC_INVITATION_INVALID");
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT count(*) FROM family_memberships WHERE family_id = ?::uuid"
                      + " AND status = 'ACTIVE'",
                  Integer.class,
                  f1.toString()))
          .as("F1 只多一个成员")
          .isEqualTo(2);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName("一个人并发接受两家的邀请：恰好一个 200、另一个 422 ACC_ALREADY_IN_FAMILY，只在一个家庭里（INV-I32）")
  void concurrentAcceptsOfTwoFamiliesYieldOneJoin() throws Exception {
    // INV-I32（BR-01；决策 03：唯一索引兜底，撞了翻成 422）
    TestAccounts.TestAccount zhang = testAccounts.create("cnsz" + suffix());
    UUID f1 = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.createFamilyLedger(f1, "张家", zhang.userId());
    testFamilies.issueInvitation(f1, zhang.userId());
    String codeF1 = activeInvitationCode(f1);
    TestAccounts.TestAccount zhao = testAccounts.create("cnsq" + suffix());
    UUID f2 = testFamilies.createFamily(zhao.userId(), "李家");
    testFamilies.createFamilyLedger(f2, "李家", zhao.userId());
    testFamilies.issueInvitation(f2, zhao.userId());
    String codeF2 = activeInvitationCode(f2);
    TestAccounts.TestAccount li = testAccounts.create("cnsl" + suffix());

    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> acceptF1 =
        () -> {
          barrier.await(5, TimeUnit.SECONDS);
          return acceptWithNewProfile(li.token(), codeF1, "李一" + suffix());
        };
    Callable<HttpResponse<String>> acceptF2 =
        () -> {
          barrier.await(5, TimeUnit.SECONDS);
          return acceptWithNewProfile(li.token(), codeF2, "李二" + suffix());
        };
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<HttpResponse<String>> first = executor.submit(acceptF1);
      Future<HttpResponse<String>> second = executor.submit(acceptF2);

      HttpResponse<String> one = first.get(30, TimeUnit.SECONDS);
      HttpResponse<String> other = second.get(30, TimeUnit.SECONDS);

      assertThat(List.of(one.statusCode(), other.statusCode())).containsExactlyInAnyOrder(200, 422);
      HttpResponse<String> rejected = one.statusCode() == 422 ? one : other;
      assertThat(errorCodeOf(rejected)).isEqualTo("ACC_ALREADY_IN_FAMILY");
      Integer familiesWithActiveMembership =
          jdbcTemplate.queryForObject(
              "SELECT count(DISTINCT family_id) FROM family_memberships"
                  + " WHERE user_id = ?::uuid AND status = 'ACTIVE'",
              Integer.class,
              li.userId().toString());
      assertThat(familiesWithActiveMembership).as("li 只在一个家庭里").isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }
  }

  /** 从一个自己的客户端地址、带会话 Cookie、新建档案接受一个码（限流的计数不和别的用例串）。 */
  private HttpResponse<String> acceptWithNewProfile(String token, String code, String profileName)
      throws Exception {
    HttpRequest.Builder builder =
        TestClients.withIp(http.builder("/api/v1/invitations/accept"), TestClients.clientIp());
    builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    builder.header(HttpHeaders.CONTENT_TYPE, "application/json");
    builder.POST(
        HttpRequest.BodyPublishers.ofString(
            IntegrationHttp.json(Map.of("code", code, "newProfile", Map.of("name", profileName)))));
    return http.send(builder.build());
  }

  /** 一个家庭状态有效的邀请码。 */
  private String activeInvitationCode(UUID familyId) {
    return jdbcTemplate.queryForObject(
        "SELECT code FROM invitations WHERE family_id = ?::uuid AND status = 'ACTIVE'",
        String.class,
        familyId.toString());
  }

  /** 响应正文里的错误码（并发用例只看它）。 */
  private String errorCodeOf(HttpResponse<String> response) throws Exception {
    return objectMapper
        .readValue(response.body(), new TypeReference<Map<String, Object>>() {})
        .get("code")
        .toString();
  }
}
