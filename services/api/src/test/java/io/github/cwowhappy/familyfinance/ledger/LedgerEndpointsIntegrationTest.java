package io.github.cwowhappy.familyfinance.ledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.ledger.application.dto.CurrentLedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerListResponse;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.ObjectMapper;

/**
 * 账本的三个接口（列表、详情、记住当前选中的账本）在整条主过滤链上的行为。 用例是 LGR-I01 到 LGR-I17 和 LGR-D09，见 test-cases/个人账本.md；
 * 账本列表的家庭账本和回退标志是 PER-I05 到 PER-I08（设计 1.4、2.4 节），见 test-cases/账本与权限.md。
 *
 * <p>这时还没有登录的接口，测试里的“登录”就是 {@link TestAccounts} 造出来的会话； “换新会话”是给同一个用户再造一个会话。 家庭和成员关系由 {@link
 * TestFamilies} 用聚合和仓储直接造（家庭的接口到 F-004 的 Task 5 才有）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class LedgerEndpointsIntegrationTest extends AbstractIntegrationTest {

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 包住真实的账本仓储：给“一次请求只查几次账本”的核对用，行为照旧。 */
  @MockitoSpyBean private LedgerRepository ledgers;

  private final HttpClient client = HttpClient.newHttpClient();

  @Test
  @DisplayName("没有登录时账本列表是 401（LGR-I01）")
  void ledgersRequireLogin() throws Exception {
    HttpResponse<String> response = get("/api/v1/ledgers", null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("新注册的用户只有一本个人账本，字段是默认值，当前账本就是它（LGR-I02）")
  void newUserSeesOnlyThePersonalLedger() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgr" + randomSuffix());

    HttpResponse<String> response = get("/api/v1/ledgers", account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    LedgerListResponse body = objectMapper.readValue(response.body(), LedgerListResponse.class);
    assertThat(body.currentLedgerId()).isEqualTo(account.ledgerId());
    assertThat(body.items()).hasSize(1);
    LedgerResponse item = body.items().get(0);
    assertThat(item.id()).isEqualTo(account.ledgerId());
    assertThat(item.name()).isEqualTo("我的账本");
    assertThat(item.type()).isEqualTo(LedgerType.PERSONAL);
    assertThat(item.icon()).isEqualTo("default");
    assertThat(item.baseCurrency()).isEqualTo("CNY");
    assertThat(item.enabledCurrencies()).containsExactly("CNY");
    assertThat(item.status()).isEqualTo(LedgerStatus.ACTIVE);
    assertThat(item.createdAt()).isNotNull();
  }

  @Test
  @DisplayName("账本列表里没有别人的账本（LGR-I03）")
  void ledgersListOmitsOtherUsersLedgers() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("lgz" + randomSuffix());
    TestAccounts.TestAccount li = testAccounts.create("lgl" + randomSuffix());

    LedgerListResponse body = listLedgers(zhang);

    assertThat(body.items()).extracting(LedgerResponse::id).containsExactly(zhang.ledgerId());
    assertThat(body.items()).extracting(LedgerResponse::id).doesNotContain(li.ledgerId());
  }

  @Test
  @DisplayName("必须先改密码时，账本列表是 403、ACC_PASSWORD_CHANGE_REQUIRED（LGR-I04）")
  void mustChangePasswordBlocksLedgerList() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgp" + randomSuffix(), true);

    HttpResponse<String> response = get("/api/v1/ledgers", account.token());

    assertThat(response.statusCode()).isEqualTo(403);
    assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("没有登录时账本的详情是 401（LGR-I05）")
  void ledgerDetailRequiresLogin() throws Exception {
    HttpResponse<String> response = get("/api/v1/ledgers/" + UUID.randomUUID(), null);

    assertThat(response.statusCode()).isEqualTo(401);
    assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("所有者能读自己的账本（LGR-I06）")
  void ownerReadsOwnLedger() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgo" + randomSuffix());

    HttpResponse<String> response = get("/api/v1/ledgers/" + account.ledgerId(), account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    LedgerResponse body = objectMapper.readValue(response.body(), LedgerResponse.class);
    assertThat(body.id()).isEqualTo(account.ledgerId());
    assertThat(body.name()).isEqualTo("我的账本");
    assertThat(body.type()).isEqualTo(LedgerType.PERSONAL);
    assertThat(body.icon()).isEqualTo("default");
    assertThat(body.baseCurrency()).isEqualTo("CNY");
    assertThat(body.enabledCurrencies()).containsExactly("CNY");
    assertThat(body.status()).isEqualTo(LedgerStatus.ACTIVE);
    assertThat(body.createdAt()).isNotNull();
  }

  @Test
  @DisplayName("读别人的账本是 403，正文只有统一的四个字段，没有任何账本的数据（LGR-I07）")
  void othersLedgerIs403WithoutData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("lgz" + randomSuffix());
    TestAccounts.TestAccount li = testAccounts.create("lgl" + randomSuffix());

    HttpResponse<String> response = get("/api/v1/ledgers/" + li.ledgerId(), zhang.token());

    ErrorResponse body = assertError(response, 403, "FORBIDDEN");
    assertThat(body.message()).isEqualTo("没有权限做这个操作");
    // FS-SEC-01：403 的正文不带任何数据，键只有统一的四个
    Map<String, Object> parsed =
        objectMapper.readValue(
            response.body(), new tools.jackson.core.type.TypeReference<Map<String, Object>>() {});
    assertThat(parsed.keySet())
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  @Test
  @DisplayName("不存在的账本和别人的账本看起来一样：403、FORBIDDEN、同一句说明（LGR-I08）")
  void unknownLedgerLooksLikeOthersLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("lgz" + randomSuffix());
    TestAccounts.TestAccount li = testAccounts.create("lgl" + randomSuffix());

    HttpResponse<String> forOthers = get("/api/v1/ledgers/" + li.ledgerId(), zhang.token());
    HttpResponse<String> forUnknown = get("/api/v1/ledgers/" + UUID.randomUUID(), zhang.token());

    ErrorResponse othersBody = assertError(forOthers, 403, "FORBIDDEN");
    ErrorResponse unknownBody = assertError(forUnknown, 403, "FORBIDDEN");
    assertThat(unknownBody.code()).isEqualTo(othersBody.code());
    assertThat(unknownBody.message()).isEqualTo(othersBody.message());
    assertThat(unknownBody.details()).isEqualTo(othersBody.details());
  }

  @Test
  @DisplayName("必须先改密码时，账本的详情也是 403、ACC_PASSWORD_CHANGE_REQUIRED（LGR-I09）")
  void mustChangePasswordBlocksLedgerDetail() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgp" + randomSuffix(), true);

    HttpResponse<String> response = get("/api/v1/ledgers/" + account.ledgerId(), account.token());

    assertThat(response.statusCode()).isEqualTo(403);
    assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("没有登录时记住当前账本是 401（LGR-I10）")
  void currentLedgerRequiresLogin() throws Exception {
    HttpResponse<String> response =
        putJson(
            "/api/v1/users/me/current-ledger",
            null,
            "{\"ledgerId\":\"" + UUID.randomUUID() + "\"}");

    assertThat(response.statusCode()).isEqualTo(401);
    assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("选中的账本被记住：换一个新会话（换设备）之后仍然是它（LGR-I11）")
  void selectionIsRememberedAcrossSessions() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgr" + randomSuffix());

    HttpResponse<String> selected =
        putJson(
            "/api/v1/users/me/current-ledger",
            account.token(),
            "{\"ledgerId\":\"" + account.ledgerId() + "\"}");

    // 200，响应里是选中的账本
    assertThat(selected.statusCode()).isEqualTo(200);
    CurrentLedgerResponse body =
        objectMapper.readValue(selected.body(), CurrentLedgerResponse.class);
    assertThat(body.currentLedgerId()).isEqualTo(account.ledgerId());
    // ledger_selections 里这个用户有一行，指向它
    assertThat(selectionCount(account.userId())).isEqualTo(1);
    assertThat(selectionLedgerId(account.userId())).isEqualTo(account.ledgerId());
    // 之后账本列表里的 currentLedgerId 也是它
    assertThat(listLedgers(account).currentLedgerId()).isEqualTo(account.ledgerId());
    // 退出之后换一个新会话“登录”：还是它（换设备也记得）
    TestAccounts.TestAccount renewed = testAccounts.newSession(account);
    assertThat(listLedgers(renewed).currentLedgerId()).isEqualTo(account.ledgerId());
  }

  @Test
  @DisplayName("选别人的账本是 403，选择没有记下（LGR-I12）")
  void selectingOthersLedgerIs403() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("lgz" + randomSuffix());
    TestAccounts.TestAccount li = testAccounts.create("lgl" + randomSuffix());

    HttpResponse<String> response =
        putJson(
            "/api/v1/users/me/current-ledger",
            zhang.token(),
            "{\"ledgerId\":\"" + li.ledgerId() + "\"}");

    assertError(response, 403, "FORBIDDEN");
    assertThat(selectionCount(zhang.userId())).isZero();
  }

  @Test
  @DisplayName("选不存在的账本也是 403（LGR-I13）")
  void selectingUnknownLedgerIs403() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgu" + randomSuffix());

    HttpResponse<String> response =
        putJson(
            "/api/v1/users/me/current-ledger",
            account.token(),
            "{\"ledgerId\":\"" + UUID.randomUUID() + "\"}");

    ErrorResponse body = assertError(response, 403, "FORBIDDEN");
    assertThat(body.message()).isEqualTo("没有权限做这个操作");
    assertThat(selectionCount(account.userId())).isZero();
  }

  @Test
  @DisplayName("请求体读不了是 400：不是合法的 JSON、标识不是合法的 UUID 都一样，也不记行")
  void unreadableSelectionBodyIs400() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgb" + randomSuffix());

    HttpResponse<String> notJson =
        putJson("/api/v1/users/me/current-ledger", account.token(), "{not json");
    HttpResponse<String> badUuid =
        putJson(
            "/api/v1/users/me/current-ledger", account.token(), "{\"ledgerId\":\"not-a-uuid\"}");

    assertError(notJson, 400, "BAD_REQUEST");
    assertError(badUuid, 400, "BAD_REQUEST");
    assertThat(selectionCount(account.userId())).isZero();
  }

  @Test
  @DisplayName("再选一次是更新不是另插一行：这个用户仍然只有一行（LGR-I14）")
  void selectingTwiceKeepsOneRow() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgs" + randomSuffix());

    HttpResponse<String> first =
        putJson(
            "/api/v1/users/me/current-ledger",
            account.token(),
            "{\"ledgerId\":\"" + account.ledgerId() + "\"}");
    HttpResponse<String> second =
        putJson(
            "/api/v1/users/me/current-ledger",
            account.token(),
            "{\"ledgerId\":\"" + account.ledgerId() + "\"}");

    assertThat(first.statusCode()).isEqualTo(200);
    assertThat(second.statusCode()).isEqualTo(200);
    assertThat(selectionCount(account.userId())).isEqualTo(1);
    assertThat(selectionLedgerId(account.userId())).isEqualTo(account.ledgerId());
  }

  @Test
  @DisplayName("必须先改密码时，记住当前账本也是 403、ACC_PASSWORD_CHANGE_REQUIRED（LGR-I15）")
  void mustChangePasswordBlocksSelection() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgp" + randomSuffix(), true);

    HttpResponse<String> response =
        putJson(
            "/api/v1/users/me/current-ledger",
            account.token(),
            "{\"ledgerId\":\"" + account.ledgerId() + "\"}");

    assertThat(response.statusCode()).isEqualTo(403);
    assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    assertThat(selectionCount(account.userId())).isZero();
  }

  @Test
  @DisplayName("跨站的和同源但不是 JSON 的选择都是 403，选择没有记下（LGR-I16）")
  void crossSiteOrNonJsonSelectionIs403() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgc" + randomSuffix());
    String body = "{\"ledgerId\":\"" + account.ledgerId() + "\"}";

    // 跨站：浏览器发的跨站请求带着别的站点的 Origin
    HttpResponse<String> crossSite =
        putWithHeaders(
            "/api/v1/users/me/current-ledger",
            account.token(),
            body,
            Map.of(HttpHeaders.ORIGIN, "https://evil.example"));
    HttpResponse<String> nonJson =
        putWithHeaders(
            "/api/v1/users/me/current-ledger",
            account.token(),
            body,
            Map.of("Sec-Fetch-Site", "same-origin", HttpHeaders.CONTENT_TYPE, "text/plain"));

    assertError(crossSite, 403, "FORBIDDEN");
    assertError(nonJson, 403, "FORBIDDEN");
    assertThat(selectionCount(account.userId())).isZero();
  }

  @Test
  @DisplayName("首版不能新建、修改、删除账本：POST、PUT、DELETE 都是 405，Allow 里只有 GET（LGR-I17）")
  void ledgerCreateUpdateDeleteAreNotAllowed() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgm" + randomSuffix());

    HttpResponse<String> created = sendNoBody("POST", "/api/v1/ledgers", account.token());
    HttpResponse<String> updated =
        sendNoBody("PUT", "/api/v1/ledgers/" + account.ledgerId(), account.token());
    HttpResponse<String> deleted =
        sendNoBody("DELETE", "/api/v1/ledgers/" + account.ledgerId(), account.token());

    for (HttpResponse<String> response : List.of(created, updated, deleted)) {
      assertError(response, 405, "METHOD_NOT_ALLOWED");
      assertThat(response.headers().firstValue(HttpHeaders.ALLOW)).hasValue("GET");
    }
  }

  @Test
  @DisplayName("每个用户最多一行选择：直接插第二行被唯一约束拒绝（LGR-D09）")
  void selectionIsUniquePerUser() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("lgd" + randomSuffix());
    insertSelection(UUID.randomUUID(), account.userId(), account.ledgerId());

    assertThatThrownBy(
            () -> insertSelection(UUID.randomUUID(), account.userId(), account.ledgerId()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_ledger_selections_user_id");
  }

  @Test
  @DisplayName("没有家庭的人的账本列表只有个人账本：familyId 是空、fellBackToPersonal 是假（PER-I05）")
  void listWithoutFamilyShowsOnlyThePersonalLedger() throws Exception {
    TestAccounts.TestAccount wang = testAccounts.create("pe5" + randomSuffix());

    LedgerListResponse body = listLedgers(wang);

    assertThat(body.items()).hasSize(1);
    assertThat(body.items().get(0).id()).isEqualTo(wang.ledgerId());
    assertThat(body.items().get(0).familyId()).isNull();
    assertThat(body.fellBackToPersonal()).isFalse();
  }

  @Test
  @DisplayName("成员能读家庭账本：类型是 FAMILY、familyId 是家庭、名称是家庭名称；个人账本没有 familyId（PER-I06）")
  void memberReadsFamilyLedgerWithFamilyFields() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("pe6z" + randomSuffix());
    TestAccounts.TestAccount li = testAccounts.create("pe6l" + randomSuffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.addMember(familyId, li.userId());
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());

    HttpResponse<String> familyResponse = get("/api/v1/ledgers/" + familyLedgerId, li.token());
    HttpResponse<String> personalResponse = get("/api/v1/ledgers/" + li.ledgerId(), li.token());

    assertThat(familyResponse.statusCode()).isEqualTo(200);
    LedgerResponse familyLedger =
        objectMapper.readValue(familyResponse.body(), LedgerResponse.class);
    assertThat(familyLedger.type()).isEqualTo(LedgerType.FAMILY);
    assertThat(familyLedger.familyId()).isEqualTo(familyId);
    assertThat(familyLedger.name()).isEqualTo("张家");
    assertThat(personalResponse.statusCode()).isEqualTo(200);
    LedgerResponse personal = objectMapper.readValue(personalResponse.body(), LedgerResponse.class);
    assertThat(personal.familyId()).isNull();
  }

  @Test
  @DisplayName("成员在个人账本和家庭账本之间来回切换：currentLedgerId 跟着变，两次的回退标志都是假（PER-I07）")
  void memberSwitchesBetweenPersonalAndFamilyLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("pe7z" + randomSuffix());
    TestAccounts.TestAccount li = testAccounts.create("pe7l" + randomSuffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    testFamilies.addMember(familyId, li.userId());
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    // 前置：li 的当前账本是家庭账本
    assertThat(
            putJson("/api/v1/users/me/current-ledger", li.token(), ledgerBody(familyLedgerId))
                .statusCode())
        .isEqualTo(200);

    HttpResponse<String> toPersonal =
        putJson("/api/v1/users/me/current-ledger", li.token(), ledgerBody(li.ledgerId()));
    HttpResponse<String> afterToPersonal = get("/api/v1/ledgers", li.token());
    HttpResponse<String> backToFamily =
        putJson("/api/v1/users/me/current-ledger", li.token(), ledgerBody(familyLedgerId));
    HttpResponse<String> afterBack = get("/api/v1/ledgers", li.token());

    assertThat(toPersonal.statusCode()).isEqualTo(200);
    LedgerListResponse first =
        objectMapper.readValue(afterToPersonal.body(), LedgerListResponse.class);
    assertThat(first.currentLedgerId()).isEqualTo(li.ledgerId());
    assertThat(first.fellBackToPersonal()).isFalse();
    assertThat(backToFamily.statusCode()).isEqualTo(200);
    LedgerListResponse second = objectMapper.readValue(afterBack.body(), LedgerListResponse.class);
    assertThat(second.currentLedgerId()).isEqualTo(familyLedgerId);
    assertThat(second.fellBackToPersonal()).isFalse();
  }

  @Test
  @DisplayName("没有家庭的人和别的家庭的管理员都选不了别人的家庭账本：403，列表里没有它，当前账本没变（PER-I08）")
  void outsidersCannotSelectAnotherFamilysLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("pe8z" + randomSuffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount wang = testAccounts.create("pe8w" + randomSuffix());
    // zhao 是另一个家庭（李家）的管理员
    TestAccounts.TestAccount zhao = testAccounts.create("pe8c" + randomSuffix());
    testFamilies.createFamily(zhao.userId(), "李家");

    HttpResponse<String> forWang =
        putJson("/api/v1/users/me/current-ledger", wang.token(), ledgerBody(familyLedgerId));
    HttpResponse<String> forZhao =
        putJson("/api/v1/users/me/current-ledger", zhao.token(), ledgerBody(familyLedgerId));

    assertError(forWang, 403, "FORBIDDEN");
    assertError(forZhao, 403, "FORBIDDEN");
    LedgerListResponse wangList = listLedgers(wang);
    assertThat(wangList.items()).extracting(LedgerResponse::id).doesNotContain(familyLedgerId);
    assertThat(wangList.currentLedgerId()).isEqualTo(wang.ledgerId());
    LedgerListResponse zhaoList = listLedgers(zhao);
    assertThat(zhaoList.items()).extracting(LedgerResponse::id).doesNotContain(familyLedgerId);
    assertThat(zhaoList.currentLedgerId()).isEqualTo(zhao.ledgerId());
  }

  @Test
  @DisplayName("成员的账本列表：个人在前家庭在后，当前是家庭账本，回退标志是假（PER-I04）")
  void memberLedgerListShowsFamilyLedgerAsCurrent() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("pe4z" + randomSuffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("pe4l" + randomSuffix());
    testFamilies.addMember(familyId, li.userId());
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    // 接受邀请的接口在 Task 8（它会顺带把当前账本切到家庭账本）；那之前造“刚加入”的前置用切换的接口选 P
    assertThat(
            putJson("/api/v1/users/me/current-ledger", li.token(), ledgerBody(familyLedgerId))
                .statusCode())
        .isEqualTo(200);

    LedgerListResponse body = listLedgers(li);

    assertThat(body.items()).hasSize(2);
    assertThat(body.items().get(0).id()).isEqualTo(li.ledgerId());
    assertThat(body.items().get(0).type()).isEqualTo(LedgerType.PERSONAL);
    assertThat(body.items().get(0).familyId()).isNull();
    assertThat(body.items().get(1).id()).isEqualTo(familyLedgerId);
    assertThat(body.items().get(1).type()).isEqualTo(LedgerType.FAMILY);
    assertThat(body.items().get(1).familyId()).isEqualTo(familyId);
    assertThat(body.currentLedgerId()).isEqualTo(familyLedgerId);
    assertThat(body.fellBackToPersonal()).isFalse();
  }

  @Test
  @DisplayName("被移除的成员：会话还在，账本列表只剩个人账本、回退标志是真的，选回个人账本后标志变假（PER-I09）")
  void removedMemberFallsBackToPersonalLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("pe9z" + randomSuffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    TestAccounts.TestAccount li = testAccounts.create("pe9l" + randomSuffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    assertThat(
            putJson("/api/v1/users/me/current-ledger", li.token(), ledgerBody(familyLedgerId))
                .statusCode())
        .as("前置：li 记住的账本是 P")
        .isEqualTo(200);

    HttpResponse<String> removed =
        sendNoBody(
            "DELETE", "/api/v1/families/current/memberships/" + liMembershipId, zhang.token());
    assertThat(removed.statusCode()).as("前置：li 被移除").isEqualTo(204);

    HttpResponse<String> me = get("/api/v1/users/me", li.token());
    assertThat(me.statusCode()).as("被移除不断会话").isEqualTo(200);
    LedgerListResponse afterRemoval = listLedgers(li);
    assertThat(afterRemoval.items()).hasSize(1);
    assertThat(afterRemoval.items().get(0).id()).isEqualTo(li.ledgerId());
    assertThat(afterRemoval.currentLedgerId()).isEqualTo(li.ledgerId());
    assertThat(afterRemoval.fellBackToPersonal()).isTrue();
    HttpResponse<String> selectedBack =
        putJson("/api/v1/users/me/current-ledger", li.token(), ledgerBody(li.ledgerId()));
    assertThat(selectedBack.statusCode()).isEqualTo(200);
    assertThat(listLedgers(li).fellBackToPersonal()).isFalse();
  }

  /** 列出自己的账本。 */
  private LedgerListResponse listLedgers(TestAccounts.TestAccount account) throws Exception {
    HttpResponse<String> response = get("/api/v1/ledgers", account.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readValue(response.body(), LedgerListResponse.class);
  }

  @Test
  @DisplayName("账本的详情一次请求只查一次账本：权限判定和取账本共用同一次查询")
  void detailQueriesTheLedgerOnce() throws Exception {
    // 造数（TestAccounts 建账本）和会话都可能查过仓储，核对之前把计数清掉，只看这一次请求
    TestAccounts.TestAccount account = testAccounts.create("lgq" + randomSuffix());
    clearInvocations(ledgers);

    HttpResponse<String> response = get("/api/v1/ledgers/" + account.ledgerId(), account.token());

    assertThat(response.statusCode()).isEqualTo(200);
    // 恰好一次：次数是 0 说明替身没有包进真正干活的 bean，大于 1 说明权限判定和取账本各查了一遍
    verify(ledgers, times(1)).findById(account.ledgerId());
  }

  /** 发一个带会话 Cookie 的 GET 请求；token 为空时不带。 */
  private HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).GET();
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  /** 发一个带会话 Cookie 的 JSON PUT 请求；token 为空时不带 Cookie。 */
  private HttpResponse<String> putJson(String path, String token, String body) throws Exception {
    return putWithHeaders(path, token, body, Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 选当前账本的请求体。 */
  private static String ledgerBody(UUID ledgerId) {
    return "{\"ledgerId\":\"" + ledgerId + "\"}";
  }

  /** 发一个 PUT 请求，请求头由用例指定；token 为空时不带 Cookie。 */
  private HttpResponse<String> putWithHeaders(
      String path, String token, String body, Map<String, String> headers) throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(uri(path)).PUT(HttpRequest.BodyPublishers.ofString(body));
    headers.forEach(builder::header);
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  /** 发一个没有正文的请求（方法由用例指定），不带 Content-Type（同源的检查对没有正文的请求放行）。 */
  private HttpResponse<String> sendNoBody(String method, String path, String token)
      throws Exception {
    HttpRequest request =
        HttpRequest.newBuilder(uri(path))
            .header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token)
            .method(method, HttpRequest.BodyPublishers.noBody())
            .build();
    return client.send(request, HttpResponse.BodyHandlers.ofString());
  }

  private URI uri(String path) {
    return URI.create("http://localhost:" + port + path);
  }

  /** 断言这是一个统一的错误响应，返回解析后的内容。 */
  private ErrorResponse assertError(HttpResponse<String> response, int status, String code)
      throws Exception {
    assertThat(response.statusCode()).isEqualTo(status);
    assertThat(response.headers().firstValue(HttpHeaders.CONTENT_TYPE))
        .hasValueSatisfying(contentType -> assertThat(contentType).startsWith("application/json"));
    ErrorResponse body = objectMapper.readValue(response.body(), ErrorResponse.class);
    assertThat(body.code()).isEqualTo(code);
    assertThat(body.message()).isNotBlank();
    assertThat(body.details()).isNotNull();
    assertThat(body.requestId())
        .isEqualTo(response.headers().firstValue(RequestIdFilter.HEADER).orElse(null));
    return body;
  }

  /** 用户在 ledger_selections 里的行数。 */
  private int selectionCount(UUID userId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM ledger_selections WHERE user_id = ?::uuid",
            Integer.class,
            userId.toString());
    return count == null ? 0 : count;
  }

  /** 用户记下的账本的标识。 */
  private UUID selectionLedgerId(UUID userId) {
    return jdbcTemplate.queryForObject(
        "SELECT ledger_id FROM ledger_selections WHERE user_id = ?::uuid",
        (rs, rowNum) -> rs.getObject("ledger_id", UUID.class),
        userId.toString());
  }

  /** 直接插一行选择，列的取值和迁移的约束对应。 */
  private void insertSelection(UUID id, UUID userId, UUID ledgerId) {
    jdbcTemplate.update(
        """
        INSERT INTO ledger_selections (id, user_id, ledger_id, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?::uuid, ?, ?)
        """,
        id.toString(),
        userId.toString(),
        ledgerId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
