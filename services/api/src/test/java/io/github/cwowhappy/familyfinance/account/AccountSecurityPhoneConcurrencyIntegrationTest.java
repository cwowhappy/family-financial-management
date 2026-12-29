package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.AccountSecurityController;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.BoundPhoneAccounts;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 两个账号同时绑同一个手机号、同一个验证码被同时校验（设计 1.6 节）。用例是 BND-C01、BND-C03，见 test-cases/绑定与解绑.md 第 4 章， 写法照 {@code
 * RegistrationIntegrationTest.concurrentRegistrationsYieldOneCreated}：两个线程各带自己的会话同时发请求， {@code
 * CyclicBarrier} 加 {@code ExecutorService} 对齐。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class AccountSecurityPhoneConcurrencyIntegrationTest extends AbstractIntegrationTest {

  /** 用例表的起点时刻：上海时间 2026-12-29 09:00。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 并发绑定的号码（夹具约定：139 开头的假号段）。 */
  private static final String PHONE = "13900000002";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private FieldCipher fieldCipher;

  private TestRequests requests;

  private BoundPhoneAccounts boundAccounts;

  @BeforeEach
  void setUp() throws Exception {
    requests = new TestRequests(port, objectMapper);
    boundAccounts = new BoundPhoneAccounts(testAccounts, requests, objectMapper);
    // 用例之间互不依赖：清掉共享夹具号码留下的验证码行和手机号绑定（本 feature 的表和列，
    // 照 VerificationCodeRepositoryIntegrationTest 清 verification_codes 的做法；集成测试按类串行跑，不会影响别的类）
    jdbcTemplate.update("DELETE FROM verification_codes");
    jdbcTemplate.update(
        "UPDATE users SET phone_ciphertext = NULL, phone_blind_index = NULL, phone_bound_at = NULL"
            + " WHERE phone_blind_index IS NOT NULL");
    TestClock.set(T0);
  }

  @AfterEach
  void resetClock() throws Exception {
    TestClock.reset();
  }

  @Test
  @DisplayName("两个账号并发绑同一个号码：恰好一个 200，另一个 422 INVALID，库里没有两行绑着同一个号码（BND-C01）")
  void concurrentBindingsOfSamePhoneYieldOneBound() throws Exception {
    // 甲、乙各自发码并取到各自的码：后发的码遮住先发的（findLatestUsable 只取这个号码最近一条可用的行），
    // 先发码的账号在校验这一步就失败，走不到落库与唯一约束（设计 1.6 节）
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    String jiaCode = sendAndFetch(jia);
    TestClock.advance(Duration.ofSeconds(61));
    TestAccounts.TestAccount yi = testAccounts.create("yi" + TestNames.randomSuffix());
    String yiCode = sendAndFetch(yi);

    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> jiaBind = () -> bindThrough(jia, jiaCode, barrier);
    Callable<HttpResponse<String>> yiBind = () -> bindThrough(yi, yiCode, barrier);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<HttpResponse<String>> first = executor.submit(jiaBind);
      Future<HttpResponse<String>> second = executor.submit(yiBind);

      HttpResponse<String> one = first.get(30, TimeUnit.SECONDS);
      HttpResponse<String> other = second.get(30, TimeUnit.SECONDS);

      assertThat(List.of(one.statusCode(), other.statusCode()))
          .as("恰好一个绑定成功")
          .containsExactlyInAnyOrder(200, 422);
      HttpResponse<String> rejected = one.statusCode() == 422 ? one : other;
      // 先发码的甲绑不上（设计 1.6 节），失败只有两种可达的取值（REVOKED 不可达）：
      // 甲自己的验证码行没被任何人消费过（后发码的乙提交自己的绑定只消费乙的行），findLatestUsable
      // 对甲总有可用的一行——所以不会走到“没有可用的行”的 REVOKED；可达的分支是：
      // 进校验时乙还没提交，最新的可用行是乙的行、甲的码对不上散列 → ACC_VERIFICATION_CODE_INVALID；
      // 进查重时乙已提交（号码已被别的账号绑定命中），或校验通过（此时最新可用行退回甲自己的行）、
      // 落库在提交时撞 ux_users_phone_blind_index → ACC_PHONE_TAKEN
      assertThat(new ErrorResponseAssert(rejected, objectMapper).code())
          .isIn("ACC_VERIFICATION_CODE_INVALID", "ACC_PHONE_TAKEN");
      // 数据库里没有两行绑着同一个号码（唯一约束是最后一道兜底，BND-D01 在数据层钉住约束本身）
      assertThat(rowsBoundToPhone()).isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  @DisplayName("同一个验证码被两个请求同时校验：恰好一个绑定成功，另一个 INVALID（BND-C03，一次一用）")
  void concurrentUseOfSameCodeYieldsOneSuccess() throws Exception {
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    String code = sendAndFetch(jia);

    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> bind = () -> bindThrough(jia, code, barrier);
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<HttpResponse<String>> first = executor.submit(bind);
      Future<HttpResponse<String>> second = executor.submit(bind);

      HttpResponse<String> one = first.get(30, TimeUnit.SECONDS);
      HttpResponse<String> other = second.get(30, TimeUnit.SECONDS);

      // consumeIfUsable 只有一个拿到 1 行，后到的整体回滚（设计 1.6 节）
      assertThat(List.of(one.statusCode(), other.statusCode())).containsExactlyInAnyOrder(200, 422);
      HttpResponse<String> rejected = one.statusCode() == 422 ? one : other;
      // 后到者的错误码取决于它相对先到者提交的四个时刻（一次一用，设计 1.6 节）：
      // findById 在提交之后 → 入口“已绑定”命中 ACC_PHONE_ALREADY_BOUND；
      // findById 在提交之前、查重在提交之后（READ COMMITTED 下两条独立查询）→ 查重看到自己刚绑上的行
      // ACC_PHONE_TAKEN；findLatestUsable 在提交之后 → 没有可用的行 ACC_VERIFICATION_CODE_REVOKED；
      // 走到 consumeIfUsable → 等到先到者提交后拿到 0 行 ACC_VERIFICATION_CODE_INVALID。
      // 用例钉住的是一次一用：恰好一个 200、另一个被拦，库里只有一行绑着这个号码
      assertThat(new ErrorResponseAssert(rejected, objectMapper).code())
          .isIn(
              "ACC_VERIFICATION_CODE_INVALID",
              "ACC_VERIFICATION_CODE_REVOKED",
              "ACC_PHONE_TAKEN",
              "ACC_PHONE_ALREADY_BOUND");
      assertThat(rowsBoundToPhone()).isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }
  }

  /** 发码并取回刚发的那条：取码的断言只认自己刚发的一条（替身的内存跨测试类共享）。 */
  private String sendAndFetch(TestAccounts.TestAccount account) throws Exception {
    HttpResponse<String> sent =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE,
            account.token(),
            IntegrationHttp.json(Map.of("phone", PHONE)));
    assertThat(sent.statusCode()).as("发码应该成功：%s", sent.body()).isEqualTo(200);
    return boundAccounts.latestCode(account, PHONE);
  }

  /** 绑定的请求体。 */
  private String bindBody(String code) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("phone", PHONE);
    body.put("code", code);
    return IntegrationHttp.json(body);
  }

  /** 对齐之后并发提交绑定：进栅格、发请求、出栅格。 */
  private HttpResponse<String> bindThrough(
      TestAccounts.TestAccount account, String code, CyclicBarrier barrier) throws Exception {
    barrier.await(5, TimeUnit.SECONDS);
    HttpResponse<String> response =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE, account.token(), bindBody(code));
    barrier.await(5, TimeUnit.SECONDS);
    return response;
  }

  /** 库里绑着这个号码的用户行数（按盲索引查，盲索引经同一个 FieldCipher 算）。 */
  private int rowsBoundToPhone() {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM users WHERE phone_blind_index = ?",
            Integer.class,
            fieldCipher.blindIndex("+86" + PHONE));
    return count == null ? 0 : count;
  }
}
