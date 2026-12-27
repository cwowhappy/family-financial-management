package io.github.cwowhappy.familyfinance.bookkeeping;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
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

  @Autowired private CategoryRepository categoryRepository;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  // ---------------------------------------------------------------- CAT-I01 到 I06（F-003）

  @Test
  @DisplayName("没有登录时分类列表是 401（CAT-I01）")
  void categoriesWithoutLoginAreUnauthorized() throws Exception {
    HttpResponse<String> response = http.get(categoriesPath(UUID.randomUUID()), null);

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，分类列表是 403、ACC_PASSWORD_CHANGE_REQUIRED（CAT-I02）")
  void mustChangePasswordBlocksCategories() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catr" + suffix(), true);

    HttpResponse<String> response = http.get(categoriesPath(account.ledgerId()), account.token());

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("别人的账本：带和不带 includeHidden 都是 403，正文里没有任何分类的字段（CAT-I03）")
  void othersLedgerCategoriesAre403WithoutData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catr" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catr" + suffix());

    HttpResponse<String> plain = http.get(categoriesPath(li.ledgerId()), zhang.token());
    HttpResponse<String> withHidden =
        http.get(categoriesPath(li.ledgerId()) + "?includeHidden=true", zhang.token());

    ErrorResponse plainBody = http.assertError(plain, 403, "FORBIDDEN");
    assertThat(plainBody.message()).isEqualTo("没有权限做这个操作");
    http.assertError(withHidden, 403, "FORBIDDEN");
    assertThat(http.bodyKeys(plain))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(http.bodyKeys(withHidden))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
  }

  @Test
  @DisplayName("刚建的账本看到 53 个预置分类：都是预置、状态正常、一级（CAT-I04）")
  void freshLedgerListsPresetCategoriesWithStatusAndPreset() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catr" + suffix());

    CategoryListResponse body = listCategories(account);

    assertThat(body.items()).hasSize(53);
    assertThat(body.items())
        .allSatisfy(item -> {
          assertThat(item.isPreset()).as("%s 的 isPreset", item.name()).isTrue();
          assertThat(item.status()).as("%s 的 status", item.name()).isEqualTo(CategoryStatus.ACTIVE);
          assertThat(item.parentId()).as("%s 的 parentId", item.name()).isNull();
        });
    // 收入在前、支出在后，同一类型里按 sortOrder：整条列表按类型、排序值（I05 排序值相同的再按标识）有序；
    // 预置的收入 24 项、支出 29 项（《总览》5.1 节），收入段恰好在前 24 项
    assertThat(body.items()).isSortedAccordingTo(listOrder());
    assertThat(body.items().stream().filter(item -> item.type() == CategoryType.INCOME).toList())
        .hasSize(24);
    assertThat(body.items().stream().filter(item -> item.type() == CategoryType.EXPENSE).toList())
        .hasSize(29);
    assertThat(body.items().get(23).type()).isEqualTo(CategoryType.INCOME);
    assertThat(body.items().get(24).type()).isEqualTo(CategoryType.EXPENSE);
    // 《总览》5.1 节的两个标记：餐饮两个标记都是假；利息收入、租金收入是被动收入；收回借款带本金往来
    CategoryResponse dining = categoryByName(body.items(), "餐饮");
    assertThat(dining.isPassiveIncome()).isFalse();
    assertThat(dining.isPrincipalFlow()).isFalse();
    assertThat(categoryByName(body.items(), "利息收入").isPassiveIncome()).isTrue();
    assertThat(categoryByName(body.items(), "租金收入").isPassiveIncome()).isTrue();
    assertThat(categoryByName(body.items(), "收回借款").isPrincipalFlow()).isTrue();
  }

  @Test
  @DisplayName("带 includeHidden 的列表：已隐藏的预置和自定义的都在，字段照实（CAT-I05）")
  void includeHiddenReturnsHiddenPresetAndCustomCategories() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catr" + suffix());
    UUID ledgerId = account.ledgerId();
    UUID dining = categoryId(ledgerId, "餐饮");
    // 隐藏预置的宠物；自定义咖啡（一级支出、排序 30）和早茶（挂在餐饮下、排序 1）
    hideCategory(ledgerId, "宠物");
    createCustomCategory(ledgerId, account.userId(), CategoryType.EXPENSE, "咖啡", null, 30);
    createCustomCategory(ledgerId, account.userId(), CategoryType.EXPENSE, "早茶", dining, 1);

    HttpResponse<String> response =
        http.get(categoriesPath(ledgerId) + "?includeHidden=true", account.token());
    assertThat(response.statusCode()).isEqualTo(200);
    CategoryListResponse body = http.read(response, CategoryListResponse.class);

    assertThat(body.items()).hasSize(55);
    CategoryResponse pet = categoryByName(body.items(), "宠物");
    assertThat(pet.status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(pet.isPreset()).isTrue();
    CategoryResponse coffee = categoryByName(body.items(), "咖啡");
    assertThat(coffee.isPreset()).isFalse();
    assertThat(coffee.status()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(coffee.sortOrder()).isEqualTo(30);
    CategoryResponse morningTea = categoryByName(body.items(), "早茶");
    assertThat(morningTea.isPreset()).isFalse();
    assertThat(morningTea.parentId()).isEqualTo(dining);
    // 收入在前、支出在后，同一类型里按 sortOrder、排序值相同的（餐饮和它下面的早茶都是 1）再按标识
    assertThat(body.items()).isSortedAccordingTo(listOrder());
  }

  /**
   * 分类列表的次序（设计 2.1 节）：类型按枚举的声明顺序（收入在前、支出在后），同一类型里按 {@code sortOrder}， 排序值相同的再按标识——整条列表是一个 {@code
   * Comparator}，用例里对它断言有序。
   */
  private static Comparator<CategoryResponse> listOrder() {
    return Comparator.comparing((CategoryResponse item) -> item.type())
        .thenComparingInt(CategoryResponse::sortOrder)
        .thenComparing(CategoryResponse::id);
  }

  @Test
  @DisplayName("includeHidden=false 只有正常的；值不是布尔是 422、includeHidden/INVALID_FORMAT（CAT-I06）")
  void includeHiddenFalseListsOnlyActiveAndBadValueIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catr" + suffix());
    hideCategory(account.ledgerId(), "宠物");

    HttpResponse<String> explicitFalse =
        http.get(categoriesPath(account.ledgerId()) + "?includeHidden=false", account.token());
    assertThat(explicitFalse.statusCode()).isEqualTo(200);
    CategoryListResponse body = http.read(explicitFalse, CategoryListResponse.class);
    assertThat(body.items()).hasSize(52);

    HttpResponse<String> badValue =
        http.get(categoriesPath(account.ledgerId()) + "?includeHidden=abc", account.token());
    ErrorResponse error = http.assertError(badValue, 422, "VALIDATION_FAILED");
    assertThat(error.details()).hasSize(1);
    assertThat(error.details().getFirst().field()).isEqualTo("includeHidden");
    assertThat(error.details().getFirst().code()).isEqualTo("INVALID_FORMAT");
  }

  @Test
  @DisplayName("没有登录时分类和默认值都是 401（TXN-I51）")
  void bothEndpointsRequireLogin() throws Exception {
    HttpResponse<String> categories = http.get(categoriesPath(UUID.randomUUID()), null);
    HttpResponse<String> defaults = http.get(defaultsPath(UUID.randomUUID()), null);

    http.assertError(categories, 401, "UNAUTHORIZED");
    http.assertError(defaults, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，分类和默认值都是 403、ACC_PASSWORD_CHANGE_REQUIRED（TXN-I52）")
  void mustChangePasswordBlocksBoth() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("txnc" + suffix(), true);

    HttpResponse<String> categories = http.get(categoriesPath(account.ledgerId()), account.token());
    HttpResponse<String> defaults = http.get(defaultsPath(account.ledgerId()), account.token());

    http.assertError(categories, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    http.assertError(defaults, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("别人的账本：两个接口都是 403，正文只有统一的四个字段，没有任何分类或账户的数据（TXN-I53）")
  void othersLedgerIs403WithoutData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("txnc" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("txnc" + suffix());

    HttpResponse<String> categories = http.get(categoriesPath(li.ledgerId()), zhang.token());
    HttpResponse<String> defaults = http.get(defaultsPath(li.ledgerId()), zhang.token());

    ErrorResponse categoriesBody = http.assertError(categories, 403, "FORBIDDEN");
    assertThat(categoriesBody.message()).isEqualTo("没有权限做这个操作");
    ErrorResponse defaultsBody = http.assertError(defaults, 403, "FORBIDDEN");
    assertThat(defaultsBody.message()).isEqualTo("没有权限做这个操作");
    assertThat(http.bodyKeys(categories))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(http.bodyKeys(defaults))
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
    HttpResponse<String> response = http.get(categoriesPath(owner.ledgerId()), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, CategoryListResponse.class);
  }

  /** 列表里第一个指定名称的分类。 */
  private CategoryResponse categoryByName(List<CategoryResponse> items, String name) {
    return items.stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
  }

  /** 账本里第一个指定名称的分类的标识。 */
  private UUID categoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 造数：隐藏一个预置分类（不经接口，聚合加仓储，照 TransactionDefaultsIntegrationTest 的做法）。 */
  private void hideCategory(UUID ledgerId, String name) {
    Category category =
        categoryRepository.findAllByLedgerId(ledgerId).stream()
            .filter(candidate -> candidate.getName().equals(name))
            .findFirst()
            .orElseThrow();
    category.hide(Instant.now());
    categoryRepository.save(category);
  }

  /** 造数：直接建一个自定义分类（不经接口），名称、父分类和排序照参数。 */
  private void createCustomCategory(
      UUID ledgerId, UUID createdBy, CategoryType type, String name, UUID parentId, int sortOrder) {
    Category category =
        Category.create(
            UUID.randomUUID(),
            ledgerId,
            type,
            name,
            Optional.ofNullable(parentId),
            Optional.empty(),
            false,
            false,
            createdBy,
            sortOrder,
            Instant.now());
    categoryRepository.save(category);
  }

  private String categoriesPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/categories";
  }

  private String defaultsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transaction-defaults";
  }
}
