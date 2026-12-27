package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.account.api.SessionCookies;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.api.RequestIdFilter;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestNames;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 分类的只读接口和记账默认值接口在整条主过滤链上的行为。用例是 TXN-I51 到 TXN-I54， 见 test-cases/记账.md 第 2.5 节。
 *
 * <p>TXN-I51 的两条（两个接口都是 401）照用例原文写在这一个类里；TXN-I52、TXN-I53 的默认值那一份在 {@code
 * TransactionDefaultsIntegrationTest} 里各有对应的方法。 预置分类的数量、名称和排序以种子数据为准（V0007：收入 24 行、支出 29
 * 行，sort_order 各自从 1 起）；预置分类都是一级分类、没有图标（{@code Category.copyOfTemplate} 复制时 parentId、icon 为空）。
 *
 * <p>用例之间互不依赖，各自造数据（用户名加随机后缀）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class CategoryEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant DECEMBER_26_EVENING = Instant.parse("2026-12-26T18:00:00Z");

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  private final HttpClient client = HttpClient.newHttpClient();

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("没有登录时分类和默认值都是 401（TXN-I51）")
  void bothEndpointsRequireLogin() throws Exception {
    HttpResponse<String> categories = get(categoriesPath(UUID.randomUUID()), null);
    HttpResponse<String> defaults = get(defaultsPath(UUID.randomUUID()), null);

    assertError(categories, 401, "UNAUTHORIZED");
    assertError(defaults, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，分类和默认值都是 403、ACC_PASSWORD_CHANGE_REQUIRED（TXN-I52）")
  void mustChangePasswordBlocksBoth() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("txnc" + suffix(), true);

    HttpResponse<String> categories = get(categoriesPath(account.ledgerId()), account.token());
    HttpResponse<String> defaults = get(defaultsPath(account.ledgerId()), account.token());

    assertError(categories, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    assertError(defaults, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("别人的账本：两个接口都是 403，正文只有统一的四个字段，没有任何分类或账户的数据（TXN-I53）")
  void othersLedgerIs403WithoutData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("txnc" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnc" + suffix());

    HttpResponse<String> categories = get(categoriesPath(li.ledgerId()), zhang.token());
    HttpResponse<String> defaults = get(defaultsPath(li.ledgerId()), zhang.token());

    ErrorResponse categoriesBody = assertError(categories, 403, "FORBIDDEN");
    assertThat(categoriesBody.message()).isEqualTo("没有权限做这个操作");
    ErrorResponse defaultsBody = assertError(defaults, 403, "FORBIDDEN");
    assertThat(defaultsBody.message()).isEqualTo("没有权限做这个操作");
    assertThat(bodyKeys(categories))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(bodyKeys(defaults))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  @Test
  @DisplayName("刚注册的用户看到 53 个预置分类：收入在前、支出在后，各自按 sortOrder 排（TXN-I54）")
  void listReturnsPresetCategoriesInOrder() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("txnc" + suffix());

    CategoryListResponse body = listCategories(account);

    assertThat(body.items()).hasSize(53);
    // 类型按枚举的声明顺序（收入在前），各自按 sortOrder 从 1 起（V0007 的种子行）
    List<CategoryType> expectedTypes = new ArrayList<>();
    for (int i = 0; i < 24; i++) {
      expectedTypes.add(CategoryType.INCOME);
    }
    for (int i = 0; i < 29; i++) {
      expectedTypes.add(CategoryType.EXPENSE);
    }
    assertThat(body.items())
        .extracting(CategoryResponse::type)
        .containsExactlyElementsOf(expectedTypes);
    for (int i = 0; i < 24; i++) {
      assertThat(body.items().get(i).sortOrder()).as("第 %d 项的 sortOrder", i).isEqualTo(i + 1);
    }
    for (int i = 24; i < 53; i++) {
      assertThat(body.items().get(i).sortOrder()).as("第 %d 项的 sortOrder", i).isEqualTo(i - 23);
    }
    // 首尾和分界的名称照种子的顺序（V0007）
    assertThat(body.items().get(0).name()).isEqualTo("工资收入");
    assertThat(body.items().get(23).name()).isEqualTo("其他收入");
    assertThat(body.items().get(24).name()).isEqualTo("餐饮");
    assertThat(body.items().get(52).name()).isEqualTo("其他支出");
    // “餐饮”是支出、两个标记都是假；“收回借款”是收入、isPrincipalFlow 为真（TXN-I54 的原文）
    CategoryResponse dining = categoryByName(body.items(), "餐饮");
    assertThat(dining.type()).isEqualTo(CategoryType.EXPENSE);
    assertThat(dining.isPassiveIncome()).isFalse();
    assertThat(dining.isPrincipalFlow()).isFalse();
    CategoryResponse loanBack = categoryByName(body.items(), "收回借款");
    assertThat(loanBack.type()).isEqualTo(CategoryType.INCOME);
    assertThat(loanBack.isPrincipalFlow()).isTrue();
    // 预置分类都是一级分类、没有图标（复制种子行时 parentId、icon 为空）
    assertThat(body.items())
        .allSatisfy(item -> {
          assertThat(item.parentId()).isNull();
          assertThat(item.icon()).isNull();
        });
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 读自己的分类列表并断言是 200。 */
  private CategoryListResponse listCategories(TestAccounts.TestAccount owner) throws Exception {
    HttpResponse<String> response = get(categoriesPath(owner.ledgerId()), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return objectMapper.readValue(response.body(), CategoryListResponse.class);
  }

  /** 列表里第一个指定名称的分类。 */
  private CategoryResponse categoryByName(List<CategoryResponse> items, String name) {
    return items.stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
  }

  private String categoriesPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/categories";
  }

  private String defaultsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transaction-defaults";
  }

  /** 发一个带会话 Cookie 的 GET 请求；token 为空时不带。 */
  private HttpResponse<String> get(String path, String token) throws Exception {
    HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).GET();
    if (token != null) {
      builder.header(HttpHeaders.COOKIE, SessionCookies.NAME + "=" + token);
    }
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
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

  /** 把错误响应的正文解析成键的集合（“没有任何数据”的断言用）。 */
  private Set<String> bodyKeys(HttpResponse<String> response) throws Exception {
    return objectMapper
        .readValue(response.body(), new TypeReference<java.util.Map<String, Object>>() {})
        .keySet();
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String suffix() {
    return TestNames.randomSuffix();
  }
}
