package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.AccountSecurityController;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.BoundWechatAccounts;
import io.github.cwowhappy.familyfinance.support.ErrorResponseAssert;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestNames;
import io.github.cwowhappy.familyfinance.support.TestRequests;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 微信的发起授权、回调和解绑在整条主过滤链上的行为：state 的一次性和 10 分钟有效期、三个重定向取值、 会话与审计与数据的口径，两个账号并发绑同一个微信。 用例是 BND-I12 到
 * BND-I20、BND-C02，见 test-cases/绑定与解绑.md 第 3、4 章。
 *
 * <p>夹具经 {@link BoundWechatAccounts} 造：发起授权、解析参数、回调三步都走接口，回调一律不带会话 Cookie （绑定动作在 state
 * 行上、不靠会话，公开放行由 BND-I14 钉住）。时间从 T0 起算、由 {@link TestClock} 拨动 （用例之间 reset）；账号操作限流按用户计，每条用例的账号都是新造的。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class WechatBindingEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 用例表的起点时刻：上海时间 2026-12-29 09:00。 */
  private static final Instant T0 = Instant.parse("2026-12-29T01:00:00Z");

  /** 替身配置里站点入口的缺省地址（application.yml 的 app.wechat.public-base-url），回跳从这里拼。 */
  private static final String PUBLIC_BASE_URL = "http://localhost:3000";

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  private TestRequests requests;

  private BoundWechatAccounts wechatAccounts;

  @BeforeEach
  void setUp() throws Exception {
    requests = new TestRequests(port, objectMapper);
    wechatAccounts = new BoundWechatAccounts(testAccounts, requests, objectMapper);
    // 用例之间互不依赖：清本 feature 自有的表和列（audit_logs、sessions 不动，审计按新造用户的标识计数；
    // 集成测试按类串行跑，不会影响别的类）
    jdbcTemplate.update("DELETE FROM wechat_auth_states");
    jdbcTemplate.update(
        "UPDATE users SET wechat_openid = NULL, wechat_bound_at = NULL WHERE wechat_openid IS NOT NULL");
    TestClock.set(T0);
  }

  @AfterEach
  void resetClock() throws Exception {
    TestClock.reset();
  }

  @Test
  @DisplayName("发起授权：200 带替身的授权地址，两次发起的 state 不同，已绑的乙 422 ACC_WECHAT_ALREADY_BOUND（BND-I12）")
  void startAuthorizationReturnsUrlAndRejectsBound() throws Exception {
    // BND-I12（需求第 17、23 条；决策 08；设计 2.2 节）：替身的地址回到本站回调；已绑定先拦（不写 state 行）
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    TestAccounts.TestAccount yi = testAccounts.create("yi" + TestNames.randomSuffix());

    HttpResponse<String> first = start(jia);
    HttpResponse<String> second = start(yi);
    assertThat(first.statusCode()).isEqualTo(200);
    assertThat(second.statusCode()).isEqualTo(200);
    String firstUrl = authorizationUrlOf(first);
    String secondUrl = authorizationUrlOf(second);
    // 替身：地址是本站回调带 code=test-<state>&state=<state>，state 是 43 字符（32 字节 base64url）
    assertThat(firstUrl).startsWith(PUBLIC_BASE_URL + "/api/v1/auth/wechat/callback?code=test-");
    assertThat(BoundWechatAccounts.Authorization.of(firstUrl).state())
        .hasSize(43)
        .matches("[A-Za-z0-9_-]{43}")
        .isNotEqualTo(BoundWechatAccounts.Authorization.of(secondUrl).state());

    // 乙改成已绑微信后再调：422 ACC_WECHAT_ALREADY_BOUND
    wechatAccounts.bind(yi);
    int statesBefore = countStatesOf(yi.userId());
    HttpResponse<String> bound = start(yi);
    assertThat(bound.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(bound, objectMapper))
        .isEqualTo("ACC_WECHAT_ALREADY_BOUND");
    // 已绑定先拦：这次没有写新的 state 行（乙的两行都写在绑定成功之前——发起的那行和绑定用的那行）
    assertThat(countStatesOf(yi.userId())).as("已绑定的发起不写新的 state 行").isEqualTo(statesBefore);
  }

  @Test
  @DisplayName(
      "回调绑定成功：302 wechat=bound，wechatBound 变 true 且昵称不动，审计 WECHAT_BOUND，state 行已消费（BND-I13）")
  void callbackBindsWechatWithAuditAndConsumedState() throws Exception {
    // BND-I13（需求第 18、21、25 条；决策 07；设计 2.2 节）：目标用户取自 state 行，回调不带会话 Cookie
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    UserResponse before = wechatAccounts.me(jia);
    BoundWechatAccounts.Authorization authorization = wechatAccounts.start(jia);

    HttpResponse<String> callback =
        wechatAccounts.callback(authorization.code(), authorization.state());
    assertThat(callback.statusCode()).isEqualTo(HttpURLConnection.HTTP_MOVED_TEMP);
    assertThat(callback.headers().firstValue("Location").orElse(""))
        .isEqualTo(PUBLIC_BASE_URL + "/settings/account?wechat=bound");

    UserResponse after = wechatAccounts.me(jia);
    assertThat(after.wechatBound()).as("wechatBound 变 true").isTrue();
    assertThat(after.nickname()).as("昵称不引入微信资料").isEqualTo(before.nickname());
    assertThat(after.phone()).as("手机号字段不受影响").isEqualTo(before.phone());
    assertThat(after.phoneBoundAt()).isEqualTo(before.phoneBoundAt());

    Map<String, Object> audit =
        jdbcTemplate.queryForMap(
            "SELECT action, result, target FROM audit_logs WHERE user_id = ?::uuid AND action = 'WECHAT_BOUND'",
            jia.userId().toString());
    assertThat(audit.get("action")).isEqualTo("WECHAT_BOUND");
    assertThat(audit.get("result")).isEqualTo("SUCCESS");
    assertThat(audit.get("target")).as("审计的对象是用户名（微信标识不进审计）").isEqualTo(jia.username());

    Instant consumedAt = queryConsumedAtOf(jia.userId());
    assertThat(consumedAt).as("state 行已消费（一次性）").isEqualTo(T0);
  }

  @Test
  @DisplayName("回调的四个失败分支：伪造 state、过期、重放、code 无效都 302 wechat=failed，数据不变（BND-I14）")
  void callbackFailureBranchesRedirectToFailedAndKeepDataUnchanged() throws Exception {
    // BND-I14（需求第 19 条；决策 07；设计 2.2、2.6 节）：四个分支的回调一律不带会话 Cookie 发（公开放行钉住）
    // ①伪造的 state：随机 43 字符串，findByStateHash 查不到行
    TestAccounts.TestAccount jia1 = testAccounts.create("jia" + TestNames.randomSuffix());
    BoundWechatAccounts.Authorization fresh = wechatAccounts.start(jia1);
    HttpResponse<String> forged = wechatAccounts.callback(fresh.code(), "forged-" + "a".repeat(36));
    assertThat(forged.statusCode()).isEqualTo(302);
    assertThat(locationOf(forged)).endsWith("/settings/account?wechat=failed");

    // ②state 过期：发起后把时钟拨过 10 分钟（expires_at > now 严格，恰好 10 分钟已不可用，BND-U07 同口径）
    TestAccounts.TestAccount jia2 = testAccounts.create("jia" + TestNames.randomSuffix());
    BoundWechatAccounts.Authorization expiring = wechatAccounts.start(jia2);
    TestClock.advance(Duration.ofMinutes(10));
    HttpResponse<String> expired = wechatAccounts.callback(expiring.code(), expiring.state());
    assertThat(expired.statusCode()).isEqualTo(302);
    assertThat(locationOf(expired)).endsWith("/settings/account?wechat=failed");

    // ③重放：同一个 state 回调两次，第一次成功、第二次 state 已消费
    TestAccounts.TestAccount jia3 = testAccounts.create("jia" + TestNames.randomSuffix());
    BoundWechatAccounts.Authorization replay = wechatAccounts.start(jia3);
    assertThat(locationOf(wechatAccounts.callback(replay.code(), replay.state())))
        .endsWith("/settings/account?wechat=bound");
    // 第一次回调时时钟在 T0+10 分（分支②拨过 10 分钟）；拨一分钟再重放——consumed_at
    // 若被第二次改写会变成 T0+11 分，断言才分辨得出“未改写”
    TestClock.advance(Duration.ofMinutes(1));
    HttpResponse<String> replayed = wechatAccounts.callback(replay.code(), replay.state());
    assertThat(replayed.statusCode()).isEqualTo(302);
    assertThat(locationOf(replayed)).endsWith("/settings/account?wechat=failed");
    // ③的第二次没有产生新的审计：甲只有第一次那一行；consumed_at 停在第一次回调的时刻
    assertThat(wechatBoundAudits(jia3.userId(), "SUCCESS")).isEqualTo(1);
    assertThat(queryConsumedAtOf(jia3.userId()))
        .as("重放没有改写 state 行的消费时刻")
        .isEqualTo(T0.plus(Duration.ofMinutes(10)));

    // ④code 无效：不是 test- 开头，替身换不到 openid（state 也已经用掉——一次性）
    TestAccounts.TestAccount jia4 = testAccounts.create("jia" + TestNames.randomSuffix());
    BoundWechatAccounts.Authorization invalid = wechatAccounts.start(jia4);
    HttpResponse<String> invalidCode = wechatAccounts.callback("invalid-code", invalid.state());
    assertThat(invalidCode.statusCode()).isEqualTo(302);
    assertThat(locationOf(invalidCode)).endsWith("/settings/account?wechat=failed");
    // 消费在换取 openid 之前（设计 2.2 节）：换不到时 state 行也已经消费掉了，重试要重新发起授权
    assertThat(queryConsumedAtOf(jia4.userId()))
        .as("code 无效的回调也把 state 行消费掉")
        .isEqualTo(T0.plus(Duration.ofMinutes(11)));

    // 数据不变：①②④ 的账号没绑上；③ 的账号是第一次（成功的）回调绑上的，第二次没有加东西
    for (TestAccounts.TestAccount account : List.of(jia1, jia2, jia4)) {
      assertThat(wechatAccounts.me(account).wechatBound())
          .as("%s 的微信绑定不变", account.username())
          .isFalse();
    }
    assertThat(wechatAccounts.me(jia3).wechatBound()).as("③ 只被第一次成功的回调绑定").isTrue();
  }

  @Test
  @DisplayName("乙的 state 配甲用过的 code：302 wechat=taken，乙没绑上、甲的绑定不变（BND-I15）")
  void yiBindingWithJiasCodeRedirectsToTaken() throws Exception {
    // BND-I15（需求第 20、22 条；决策 08；设计 1.4、2.2 节）：同一个 code 换出同一个 openid（BND-U06 钉的派生规则），
    // findByWechatOpenid 命中甲 → WechatTakenException → taken。甲的 code 从绑定前的发起拿（绑定之后发起会 422）
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    TestAccounts.TestAccount yi = testAccounts.create("yi" + TestNames.randomSuffix());
    BoundWechatAccounts.Authorization jias = wechatAccounts.start(jia);
    wechatAccounts.callback(jias.code(), jias.state());
    assertThat(wechatAccounts.me(jia).wechatBound()).as("甲先绑定成功").isTrue();
    BoundWechatAccounts.Authorization yis = wechatAccounts.start(yi);

    HttpResponse<String> callback = wechatAccounts.callback(jias.code(), yis.state());
    assertThat(callback.statusCode()).isEqualTo(302);
    assertThat(locationOf(callback)).endsWith("/settings/account?wechat=taken");

    assertThat(wechatAccounts.me(yi).wechatBound()).as("乙没绑上").isFalse();
    assertThat(wechatAccounts.me(jia).wechatBound()).as("甲的绑定不变").isTrue();
    assertThat(rowsBoundToWechat()).isEqualTo(1);
  }

  @Test
  @DisplayName("解绑微信：错密码 422 加审计失败，正确密码成功、会话照旧、可重绑（BND-I16）")
  void unbindWechatWithWrongPasswordAuditsFailureAndRetryWorks() throws Exception {
    // BND-I16（需求第 23、24、25 条；设计 2.2 节）：次序照解绑手机号——先口令（错则审计失败再抛）、解绑不动会话
    TestAccounts.TestAccount jia = wechatAccounts.create("jia" + TestNames.randomSuffix());
    TestAccounts.TestAccount otherSession = testAccounts.newSession(jia);

    HttpResponse<String> rejected =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_WECHAT_UNBIND,
            jia.token(),
            body("currentPassword", "wrong-pass"));
    assertThat(rejected.statusCode()).isEqualTo(422);
    assertThat(ErrorResponseAssert.codeOf(rejected, objectMapper))
        .isEqualTo("ACC_WRONG_CURRENT_PASSWORD");
    assertThat(wechatUnboundAudits(jia.userId(), "FAILURE")).isEqualTo(1);
    assertThat(wechatUnboundTarget(jia.userId(), "FAILURE"))
        .as("审计的对象是用户名")
        .isEqualTo(jia.username());
    assertThat(wechatUnboundAudits(jia.userId(), "SUCCESS")).isZero();

    HttpResponse<String> unbound =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_WECHAT_UNBIND,
            jia.token(),
            body("currentPassword", jia.password()));
    assertThat(unbound.statusCode()).isEqualTo(200);
    assertThat(objectMapper.readValue(unbound.body(), UserResponse.class).wechatBound()).isFalse();
    assertThat(wechatUnboundAudits(jia.userId(), "SUCCESS")).isEqualTo(1);

    // 解绑不动登录状态（补充说明第 9 条）：两个会话都照旧
    assertThat(requests.getWithCookie("/api/v1/users/me", jia.token()).statusCode())
        .as("发起解绑的会话照旧")
        .isEqualTo(200);
    assertThat(requests.getWithCookie("/api/v1/users/me", otherSession.token()).statusCode())
        .as("其它设备的会话照旧")
        .isEqualTo(200);

    // 解绑后可重绑（BND-I13 的流程重走一遍）
    wechatAccounts.bind(jia);
    assertThat(wechatAccounts.me(jia).wechatBound()).isTrue();
  }

  @Test
  @DisplayName("跨站：五条 POST 都是 403 FORBIDDEN，回调 GET 不受同源检查、照常按 state 判定走 302（BND-I17）")
  void crossSitePostsAreForbiddenAndCallbackGetIsNotChecked() throws Exception {
    // BND-I17（需求第 41 条；安全设计 3.2 节；设计 2.1、2.6 节）：SameOriginRequestFilter 只查改状态方法
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    List<String> postPaths =
        List.of(
            AccountSecurityController.PATH_PHONE_CODE,
            AccountSecurityController.PATH_PHONE,
            AccountSecurityController.PATH_PHONE_UNBIND,
            AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS,
            AccountSecurityController.PATH_WECHAT_UNBIND);
    for (String path : postPaths) {
      HttpResponse<String> response =
          requests.send(
              requests
                  .builder(path)
                  .header(HttpHeaders.COOKIE, "ffm_session=" + jia.token())
                  .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                  .header("Origin", "https://evil.example")
                  .POST(HttpRequest.BodyPublishers.ofString("{}"))
                  .build());
      assertThat(response.statusCode()).as("路径 %s", path).isEqualTo(403);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
          .as("路径 %s", path)
          .isEqualTo("FORBIDDEN");
    }

    // 回调是 GET、不受检（照常按 state 判定走 302）：带跨站 Origin 的回调落到“state 查不到”的 failed
    HttpResponse<String> callback =
        requests.send(
            requests
                .builder(
                    AccountSecurityController.PATH_WECHAT_CALLBACK
                        + "?code=whatever&state=whatever")
                .header("Origin", "https://evil.example")
                .GET()
                .build());
    assertThat(callback.statusCode()).as("回调 GET 不受同源检查").isEqualTo(302);
    assertThat(locationOf(callback)).endsWith("/settings/account?wechat=failed");

    // 数据不变（修复轮的显式断言）：跨站的请求全被过滤器拦在控制器之前，甲没有 state 行、没有绑上微信
    assertThat(countStatesOf(jia.userId())).as("跨站的 POST 没有写 state 行").isZero();
    assertThat(wechatAccounts.me(jia).wechatBound()).as("微信绑定不变").isFalse();
  }

  @Test
  @DisplayName("账号操作限流：甲混着调五条 POST 满 10 次、第 11 次 429、乙不受影响；临时密码用户先 403 后 429（BND-I18）")
  void accountActionRateLimitCountsAcrossTheFivePaths() throws Exception {
    // BND-I18（需求第 7 条；决策 10；设计 5.6 节）：五条路径共用一个每用户每分钟 10 次的限流器，成败都计数
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    for (int round = 0; round < 2; round++) {
      for (MixedCall call : mixedCalls()) {
        HttpResponse<String> response =
            requests.postJsonWithSession(call.path(), jia.token(), call.body());
        assertThat(response.statusCode()).as("第 %d 轮 %s", round + 1, call.path()).isNotEqualTo(429);
      }
    }
    HttpResponse<String> limited =
        requests.postNoBody(AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS, jia.token());
    assertThat(limited.statusCode()).as("第 11 次").isEqualTo(429);
    assertThat(ErrorResponseAssert.codeOf(limited, objectMapper)).isEqualTo("RATE_LIMITED");
    int retryAfter = Integer.parseInt(limited.headers().firstValue("Retry-After").orElseThrow());
    assertThat(retryAfter).isBetween(1, 60);

    // 乙立刻对没用过的新号发一条码：限流的键是用户，两个人互不影响
    TestAccounts.TestAccount yi = testAccounts.create("yi" + TestNames.randomSuffix());
    HttpResponse<String> other =
        requests.postJsonWithSession(
            AccountSecurityController.PATH_PHONE_CODE, yi.token(), body("phone", "13900000022"));
    assertThat(other.statusCode()).as("乙不受影响").isEqualTo(200);

    // 超限先 429、未超限 403 的过滤器次序（设计 2.6 节，Task 3 评审指出的直接测试）：
    // 临时密码用户对同一条路径连调 11 次——前 10 次没超限、见到 403，第 11 次超限、先见到 429
    TestAccounts.TestAccount temp = testAccounts.create("tmp" + TestNames.randomSuffix(), true);
    for (int i = 1; i <= 10; i++) {
      HttpResponse<String> response =
          requests.postNoBody(AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS, temp.token());
      assertThat(response.statusCode()).as("临时密码用户第 %d 次", i).isEqualTo(403);
      assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
          .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");
    }
    HttpResponse<String> tempLimited =
        requests.postNoBody(AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS, temp.token());
    assertThat(tempLimited.statusCode()).as("临时密码用户第 11 次").isEqualTo(429);
    assertThat(ErrorResponseAssert.codeOf(tempLimited, objectMapper)).isEqualTo("RATE_LIMITED");
    assertThat(Integer.parseInt(tempLimited.headers().firstValue("Retry-After").orElseThrow()))
        .isBetween(1, 60);
  }

  @Test
  @DisplayName("回跳缺参：不带任何查询参数、只带 state 都是 302 wechat=failed（不是 400 或 422），发起的 state 行未被消费（BND-I19）")
  void callbackWithoutCodeOrStateRedirectsToFailed() throws Exception {
    // BND-I19（需求第 19 条；FS-ACC-01 异常第 8 条；设计 2.2 节）：用户取消授权时微信回跳不带 code；
    // 两个查询参数按可缺声明 required = false，缺参不碰库、不落成 JSON 错误
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    BoundWechatAccounts.Authorization authorization = wechatAccounts.start(jia);

    HttpResponse<String> noParams =
        requests.getNoCookie(AccountSecurityController.PATH_WECHAT_CALLBACK);
    assertThat(noParams.statusCode()).isEqualTo(302);
    assertThat(locationOf(noParams)).endsWith("/settings/account?wechat=failed");

    HttpResponse<String> stateOnly =
        requests.getNoCookie(
            AccountSecurityController.PATH_WECHAT_CALLBACK + "?state=" + authorization.state());
    assertThat(stateOnly.statusCode()).isEqualTo(302);
    assertThat(locationOf(stateOnly)).endsWith("/settings/account?wechat=failed");

    // 数据不变：wechatBound 仍 false、审计没有新行、发起的 state 行未被消费
    assertThat(wechatAccounts.me(jia).wechatBound()).isFalse();
    assertThat(wechatBoundAudits(jia.userId(), "SUCCESS")).isZero();
    assertThat(queryConsumedAtOf(jia.userId())).as("state 行未被消费").isNull();
  }

  @Test
  @DisplayName("临时密码用户带会话调回调：403 ACC_PASSWORD_CHANGE_REQUIRED，数据不变（BND-I20）")
  void callbackWithTempPasswordSessionIsForbidden() throws Exception {
    // BND-I20（需求第 2 条；设计 2.6 节）：回调是 GET、不在 PasswordChangeRequiredFilter 的放行清单，过滤器在控制器之前拦下
    TestAccounts.TestAccount temp = testAccounts.create("tmp" + TestNames.randomSuffix(), true);

    HttpResponse<String> response =
        requests.getWithCookie(
            AccountSecurityController.PATH_WECHAT_CALLBACK + "?code=x&state=y", temp.token());
    assertThat(response.statusCode()).isEqualTo(403);
    assertThat(ErrorResponseAssert.codeOf(response, objectMapper))
        .isEqualTo("ACC_PASSWORD_CHANGE_REQUIRED");

    // 数据不变：没有 state 行、没有审计、wechatBound 为 false
    assertThat(countStatesOf(temp.userId())).isZero();
    assertThat(wechatBoundAudits(temp.userId(), "SUCCESS")).isZero();
    assertThat(wechatAccounts.me(temp).wechatBound()).isFalse();
  }

  @Test
  @DisplayName("并发回调：两个 state 配同一个 code，恰好一个 wechat=bound 一个 wechat=taken，库里恰好一行绑定（BND-C02）")
  void concurrentCallbacksOfSameCodeYieldOneBoundOneTaken() throws Exception {
    // BND-C02（需求第 22 条；决策 07；设计 1.6、2.2 节）。用例步骤的笔误已由控制者更正（补充说明第 9 条）：
    // 替身里各 code 各派生 openid（BND-U06），各自的 code 撞不到 wechat_openid 的约束、两个都会 bound——
    // 所以甲、乙各拿各的 state，两个线程都用甲的 code 调回调：同一个 code 换出同一个 openid，
    // 先到者 bound，后到者要么 findByWechatOpenid 命中、要么落库撞约束翻译成 taken（两条路都落 taken）
    TestAccounts.TestAccount jia = testAccounts.create("jia" + TestNames.randomSuffix());
    TestAccounts.TestAccount yi = testAccounts.create("yi" + TestNames.randomSuffix());
    BoundWechatAccounts.Authorization jias = wechatAccounts.start(jia);
    BoundWechatAccounts.Authorization yis = wechatAccounts.start(yi);

    CyclicBarrier barrier = new CyclicBarrier(2);
    Callable<HttpResponse<String>> jiaCallback = () -> through(barrier, jias.code(), jias.state());
    Callable<HttpResponse<String>> yiCallback = () -> through(barrier, jias.code(), yis.state());
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      Future<HttpResponse<String>> first = executor.submit(jiaCallback);
      Future<HttpResponse<String>> second = executor.submit(yiCallback);
      HttpResponse<String> one = first.get(30, TimeUnit.SECONDS);
      HttpResponse<String> other = second.get(30, TimeUnit.SECONDS);

      // 恰好一个 bound 一个 taken：两个重定向取值各出现一次（次序不定）
      assertThat(
              List.of(
                  locationOf(one).endsWith("/settings/account?wechat=bound"),
                  locationOf(other).endsWith("/settings/account?wechat=bound")))
          .as("恰好一个绑定成功")
          .containsExactlyInAnyOrder(true, false);
      assertThat(
              List.of(
                  locationOf(one).endsWith("/settings/account?wechat=taken"),
                  locationOf(other).endsWith("/settings/account?wechat=taken")))
          .as("恰好一个被告知微信已被其它账号使用")
          .containsExactlyInAnyOrder(true, false);
      // 任何情况下不会出现两个账号绑着同一个微信（唯一约束是最后一道兜底）
      assertThat(rowsBoundToWechat()).isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }
  }

  /** 发起授权的 POST（无正文、带会话）。 */
  private HttpResponse<String> start(TestAccounts.TestAccount account)
      throws IOException, InterruptedException {
    return requests.postNoBody(
        AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS, account.token());
  }

  /** 发起授权响应里的授权地址。 */
  private String authorizationUrlOf(HttpResponse<String> response) {
    record Url(String authorizationUrl) {}
    return objectMapper.readValue(response.body(), Url.class).authorizationUrl();
  }

  /** 回调响应的 Location。 */
  private String locationOf(HttpResponse<String> response) {
    return response.headers().firstValue("Location").orElseThrow();
  }

  /** 对齐之后并发调回调：进栅格、发请求、出栅格（照 BND-C01 的写法）。 */
  private HttpResponse<String> through(CyclicBarrier barrier, String code, String state)
      throws Exception {
    barrier.await(5, TimeUnit.SECONDS);
    HttpResponse<String> response = wechatAccounts.callback(code, state);
    barrier.await(5, TimeUnit.SECONDS);
    return response;
  }

  /** 五条 POST 的混合调用（成败都计数；正文让每条走完过滤链、落到各自的业务分支）。 */
  private record MixedCall(String path, String body) {}

  private List<MixedCall> mixedCalls() {
    return List.of(
        new MixedCall(AccountSecurityController.PATH_PHONE_CODE, body("phone", "13900000011")),
        new MixedCall(
            AccountSecurityController.PATH_PHONE, body("phone", "13900000011", "code", "000001")),
        new MixedCall(AccountSecurityController.PATH_PHONE_UNBIND, body("currentPassword", "x")),
        new MixedCall(AccountSecurityController.PATH_WECHAT_AUTHORIZATIONS, "{}"),
        new MixedCall(AccountSecurityController.PATH_WECHAT_UNBIND, body("currentPassword", "x")));
  }

  /** 某用户 WECHAT_BOUND 审计的行数。 */
  private int wechatBoundAudits(java.util.UUID userId, String result) {
    return countAudits(userId, "WECHAT_BOUND", result);
  }

  /** 某用户 WECHAT_UNBOUND 审计的行数。 */
  private int wechatUnboundAudits(java.util.UUID userId, String result) {
    return countAudits(userId, "WECHAT_UNBOUND", result);
  }

  private int countAudits(java.util.UUID userId, String action, String result) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM audit_logs WHERE user_id = ?::uuid AND action = ? AND result = ?",
            Integer.class,
            userId.toString(),
            action,
            result);
    return count == null ? 0 : count;
  }

  /** 某用户 WECHAT_UNBOUND 审计的对象（用户名）。 */
  private String wechatUnboundTarget(java.util.UUID userId, String result) {
    return jdbcTemplate.queryForObject(
        "SELECT target FROM audit_logs WHERE user_id = ?::uuid AND action = 'WECHAT_UNBOUND' AND result = ?",
        String.class,
        userId.toString(),
        result);
  }

  /** 某用户在 wechat_auth_states 里的行数。 */
  private int countStatesOf(java.util.UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM wechat_auth_states WHERE user_id = ?::uuid",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
  }

  /** 某用户的 state 行的用掉时间（最新的一行；没有行时为 null）。 */
  private Instant queryConsumedAtOf(java.util.UUID userId) {
    List<Instant> rows =
        jdbcTemplate.query(
            "SELECT consumed_at FROM wechat_auth_states WHERE user_id = ?::uuid"
                + " ORDER BY created_at DESC",
            (rs, rowNum) ->
                rs.getObject("consumed_at", java.time.OffsetDateTime.class) == null
                    ? null
                    : rs.getObject("consumed_at", java.time.OffsetDateTime.class).toInstant(),
            userId.toString());
    return rows.isEmpty() ? null : rows.get(0);
  }

  /** 库里绑着微信的用户行数。 */
  private int rowsBoundToWechat() {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM users WHERE wechat_openid IS NOT NULL", Integer.class);
    return count == null ? 0 : count;
  }

  /** 键值对的 JSON 正文。 */
  private String body(String... pairs) {
    Map<String, Object> map = new java.util.LinkedHashMap<>();
    for (int i = 0; i < pairs.length; i += 2) {
      map.put(pairs[i], pairs[i + 1]);
    }
    return io.github.cwowhappy.familyfinance.support.IntegrationHttp.json(map);
  }
}
