package io.github.cwowhappy.familyfinance.bookkeeping;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.json;
import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.fail;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategoryService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.TransactionService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.MergeCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.RecordTransactionRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionDefaultsResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 分类的写接口（新增、编辑、隐藏、取消隐藏、合并、删除）在整条主过滤链上的行为： 401、必须先改密码、跨账本的 403 由过滤器和权限判定给出（设计 2.5 节），
 * 业务规则和批量重算对着真实的库核对。见 test-cases/分类与标签.md 第 2 节。
 *
 * <p>参数校验（CAT-I23、I24、I48、I94）在独立环境的切片测试里；CAT-I28 在应用服务的单元测试里； CAT-I50、I50a（并发）在这个类的最后。
 * 用例之间互不依赖，各自造数据（用户名加随机后缀）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class CategoryWriteEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant DECEMBER_26_EVENING = Instant.parse("2026-12-26T18:00:00Z");

  /** 账户造数用的期初日期：拨动的时钟（2026-12-27）在它之后，用例的交易日期也在它之后。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  /** 用例里交易的日期：在期初日期之后、“今天”（2026-12-27）之前。 */
  private static final LocalDate DEC_26 = LocalDate.of(2026, 12, 26);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private TransactionRepository transactionRepository;

  /** 并发用例里直接调的应用服务（事务加进测试的 TransactionTemplate 里）。 */
  @Autowired private CategoryService categoryService;

  @Autowired private TransactionService transactionService;

  /** 并发用例的事务模板和查 pg_stat_activity 的 JDBC。 */
  @Autowired private TransactionTemplate transactions;

  @Autowired private JdbcTemplate jdbcTemplate;

  /** 注入的时钟（测试配置里是可拨动的 TestClock）：删除交易用。 */
  @Autowired private Clock clock;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  // ---------------------------------------------------------------- 2.2 POST /categories

  @Test
  @DisplayName("没有登录时新建分类是 401（CAT-I10）")
  void createWithoutLoginIsUnauthorized() throws Exception {
    HttpResponse<String> response =
        http.postJson(
            categoriesPath(UUID.randomUUID()), null, Map.of("type", "EXPENSE", "name", "咖啡"));

    http.assertError(response, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时新建分类是 403、ACC_PASSWORD_CHANGE_REQUIRED（CAT-I11）")
  void createWithTemporaryPasswordIsForbidden() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix(), true);

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "咖啡"));

    http.assertError(response, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("别人的账本：新建是 403，账本里没有多出来的分类（CAT-I12）")
  void createOnOthersLedgerIsForbidden() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(li.ledgerId()), zhang.token(), Map.of("type", "EXPENSE", "name", "咖啡"));

    http.assertError(response, 403, "FORBIDDEN");
    assertThat(listAll(li).items()).hasSize(53);
  }

  @Test
  @DisplayName("新建一级支出分类带本金往来标记：201，各字段照请求，排序排在 29 个预置之后（CAT-I13）")
  void createLevelOneExpenseWithPrincipalFlow() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "咖啡", "principalFlow", true));

    assertThat(response.statusCode()).isEqualTo(201);
    CategoryResponse body = http.read(response, CategoryResponse.class);
    assertThat(body.id()).isNotNull();
    assertThat(body.type()).isEqualTo(CategoryType.EXPENSE);
    assertThat(body.parentId()).isNull();
    assertThat(body.name()).isEqualTo("咖啡");
    assertThat(body.icon()).isNull();
    assertThat(body.isPassiveIncome()).isFalse();
    assertThat(body.isPrincipalFlow()).isTrue();
    assertThat(body.isPreset()).isFalse();
    assertThat(body.status()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(body.sortOrder()).isEqualTo(30);
  }

  @Test
  @DisplayName("新建二级分类：父分类、图标照请求，排序是父分类下现有最大值加 1（CAT-I14）")
  void createChildUnderDining() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining, "icon", "coffee"));

    assertThat(response.statusCode()).isEqualTo(201);
    CategoryResponse body = http.read(response, CategoryResponse.class);
    assertThat(body.parentId()).isEqualTo(dining);
    assertThat(body.icon()).isEqualTo("coffee");
    assertThat(body.sortOrder()).isEqualTo(1);
  }

  @Test
  @DisplayName("新建三级分类：挂在二级下面，排序从 1 起（CAT-I15）")
  void createGrandchildUnderChild() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID breakfast =
        createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining)).id();

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "豆浆", "parentId", breakfast));

    assertThat(response.statusCode()).isEqualTo(201);
    CategoryResponse body = http.read(response, CategoryResponse.class);
    assertThat(body.parentId()).isEqualTo(breakfast);
    assertThat(body.sortOrder()).isEqualTo(1);
  }

  @Test
  @DisplayName("新建第四级分类：422 CAT_DEPTH_EXCEEDED，没有多出来的分类（CAT-I16）")
  void createFourthLevelIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID breakfast =
        createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining)).id();
    UUID soymilk =
        createCategory(account, Map.of("type", "EXPENSE", "name", "豆浆", "parentId", breakfast))
            .id();

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "甜的", "parentId", soymilk));

    http.assertError(response, 422, "CAT_DEPTH_EXCEEDED");
    // 53 个预置 + 建成的早餐、豆浆；甜的被拦下没有多出来
    assertThat(listAll(account).items()).hasSize(55);
  }

  @Test
  @DisplayName("新建支出分类挂在收入分类下面：422 CAT_PARENT_NOT_USABLE（CAT-I17）")
  void createExpenseUnderIncomeParentIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID salary = presetId(account.ledgerId(), "工资收入");

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "加班费", "parentId", salary));

    http.assertError(response, 422, "CAT_PARENT_NOT_USABLE");
  }

  @Test
  @DisplayName("父分类在别的账本：422 CAT_PARENT_NOT_USABLE（CAT-I18）")
  void createWithParentFromOtherLedgerIsRejected() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(zhang.ledgerId()),
            zhang.token(),
            Map.of("type", "INCOME", "name", "外快", "parentId", partTime));

    http.assertError(response, 422, "CAT_PARENT_NOT_USABLE");
  }

  @Test
  @DisplayName("父分类是不存在的标识：422 CAT_PARENT_NOT_USABLE（CAT-I19）")
  void createWithRandomParentIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "咖啡", "parentId", UUID.randomUUID()));

    http.assertError(response, 422, "CAT_PARENT_NOT_USABLE");
  }

  @Test
  @DisplayName("重名：和预置的重名、和自己刚建的重名都是 422 CAT_NAME_DUPLICATE；不同父分类下可以同名（CAT-I20、I22）")
  void duplicateNamesAreRejectedButDifferentParentAllowsSameName() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID traffic = presetId(account.ledgerId(), "交通");

    // ① 和预置的餐饮重名
    HttpResponse<String> withPreset =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "餐饮"));
    http.assertError(withPreset, 422, "CAT_NAME_DUPLICATE");

    // ② 餐饮下新建早餐成功，③ 再发一次同样的请求重名
    Map<String, Object> body = Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining);
    assertThat(
            http.postJson(categoriesPath(account.ledgerId()), account.token(), body).statusCode())
        .isEqualTo(201);
    HttpResponse<String> repeat =
        http.postJson(categoriesPath(account.ledgerId()), account.token(), body);
    http.assertError(repeat, 422, "CAT_NAME_DUPLICATE");

    // CAT-I22：交通下没有早餐，同名也能建（不同父分类下不比名称）
    HttpResponse<String> underTraffic =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "早餐", "parentId", traffic));
    assertThat(underTraffic.statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("已隐藏的预置分类仍占用名称：新建同名是 422 CAT_NAME_DUPLICATE（CAT-I21）")
  void hiddenPresetStillOccupiesName() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID pet = presetId(account.ledgerId(), "宠物");
    HttpResponse<String> hidden =
        http.postNoBody(hidePath(account.ledgerId(), pet), account.token(), Map.of());
    assertThat(hidden.statusCode()).isEqualTo(200);

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "宠物"));

    http.assertError(response, 422, "CAT_NAME_DUPLICATE");
  }

  @Test
  @DisplayName("新建支出分类带被动收入标记：422 VALIDATION_FAILED，明细恰好一项 passiveIncome/UNEXPECTED（CAT-I25）")
  void createExpenseWithPassiveIncomeIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "咖啡", "passiveIncome", true));

    ErrorResponse error = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(error.details()).hasSize(1);
    assertThat(error.details().getFirst().field()).isEqualTo("passiveIncome");
    assertThat(error.details().getFirst().code()).isEqualTo("UNEXPECTED");
    assertThat(listAll(account).items()).hasSize(53);
  }

  @Test
  @DisplayName("新建收入分类带两个标记：201，两个标记都是真，排序是 25（CAT-I26）")
  void createIncomeWithBothFlags() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "INCOME", "name", "稿费", "passiveIncome", true, "principalFlow", true));

    assertThat(response.statusCode()).isEqualTo(201);
    CategoryResponse body = http.read(response, CategoryResponse.class);
    assertThat(body.isPassiveIncome()).isTrue();
    assertThat(body.isPrincipalFlow()).isTrue();
    assertThat(body.sortOrder()).isEqualTo(25);
  }

  @Test
  @DisplayName("新建收入分类不带两个标记：201，缺省都是假（CAT-I27）")
  void createIncomeWithoutFlagsDefaultsToFalse() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "INCOME", "name", "稿费"));

    assertThat(response.statusCode()).isEqualTo(201);
    CategoryResponse body = http.read(response, CategoryResponse.class);
    assertThat(body.isPassiveIncome()).isFalse();
    assertThat(body.isPrincipalFlow()).isFalse();
  }

  // ---------------------------------------------------------------- 2.3 PUT
  // /categories/{categoryId}

  @Test
  @DisplayName("没有登录和必须先改密码时，编辑分类分别是 401、403（CAT-I31、I32）")
  void updateRequiresLoginAndPasswordChange() throws Exception {
    HttpResponse<String> withoutLogin =
        http.putJson(
            categoryPath(UUID.randomUUID(), UUID.randomUUID()), null, Map.of("name", "咖啡"));
    http.assertError(withoutLogin, 401, "UNAUTHORIZED");

    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix(), true);
    HttpResponse<String> withTemporaryPassword =
        http.putJson(
            categoryPath(account.ledgerId(), UUID.randomUUID()),
            account.token(),
            Map.of("name", "咖啡"));
    http.assertError(withTemporaryPassword, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("编辑别的账本的分类：404，那个分类没有变（CAT-I33）")
  void updateCategoryInOthersLedgerIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();

    HttpResponse<String> response =
        http.putJson(categoryPath(zhang.ledgerId(), partTime), zhang.token(), Map.of("name", "外快"));

    http.assertError(response, 404, "NOT_FOUND");
    assertThat(categoryByName(listAll(li).items(), "兼职").name()).isEqualTo("兼职");
  }

  @Test
  @DisplayName("编辑一级支出分类：名称、图标、本金往来照请求改，类型、状态、预置标记、排序不变（CAT-I34）")
  void updateChangesFieldsAndKeepsInvariantOnes() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();

    HttpResponse<String> response =
        http.putJson(
            categoryPath(account.ledgerId(), coffee),
            account.token(),
            Map.of("name", "咖啡豆", "icon", "coffee", "principalFlow", true, "passiveIncome", false));

    assertThat(response.statusCode()).isEqualTo(200);
    CategoryResponse body = http.read(response, CategoryResponse.class);
    assertThat(body.name()).isEqualTo("咖啡豆");
    assertThat(body.icon()).isEqualTo("coffee");
    assertThat(body.isPrincipalFlow()).isTrue();
    assertThat(body.type()).isEqualTo(CategoryType.EXPENSE);
    assertThat(body.status()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(body.isPreset()).isFalse();
    assertThat(body.sortOrder()).isEqualTo(30);
  }

  @Test
  @DisplayName("编辑挪到别的父分类下：排序是新父分类下现有最大值加 1（CAT-I35）")
  void moveUnderParentComputesSortOrder() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining));
    createCategory(account, Map.of("type", "EXPENSE", "name", "夜宵", "parentId", dining));

    CategoryResponse body =
        updateCategory(account, coffee, Map.of("name", "咖啡", "parentId", dining));

    assertThat(body.parentId()).isEqualTo(dining);
    assertThat(body.sortOrder()).isEqualTo(3);
  }

  @Test
  @DisplayName("编辑挂自己：422 CAT_PARENT_CYCLE，分类不变（CAT-I36）")
  void updateWithSelfAsParentIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID breakfast =
        createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining)).id();

    HttpResponse<String> response =
        http.putJson(
            categoryPath(account.ledgerId(), breakfast),
            account.token(),
            Map.of("name", "早餐", "parentId", breakfast));

    http.assertError(response, 422, "CAT_PARENT_CYCLE");
    assertThat(categoryByName(listAll(account).items(), "早餐").parentId()).isEqualTo(dining);
  }

  @Test
  @DisplayName("编辑挂自己的下级：422 CAT_PARENT_CYCLE（CAT-I37）")
  void updateWithDescendantAsParentIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID breakfast =
        createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining)).id();
    UUID soymilk =
        createCategory(account, Map.of("type", "EXPENSE", "name", "豆浆", "parentId", breakfast))
            .id();

    HttpResponse<String> response =
        http.putJson(
            categoryPath(account.ledgerId(), dining),
            account.token(),
            Map.of("name", "餐饮", "parentId", soymilk));

    http.assertError(response, 422, "CAT_PARENT_CYCLE");
  }

  @Test
  @DisplayName("编辑带着下级挪到二级下面，下级会到第四级：422 CAT_DEPTH_EXCEEDED，分类不变（CAT-I38）")
  void updateBeyondThreeLevelsIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID traffic = presetId(account.ledgerId(), "交通");
    UUID breakfast =
        createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining)).id();
    createCategory(account, Map.of("type", "EXPENSE", "name", "豆浆", "parentId", breakfast));
    UUID bus =
        createCategory(account, Map.of("type", "EXPENSE", "name", "公交", "parentId", traffic)).id();

    HttpResponse<String> response =
        http.putJson(
            categoryPath(account.ledgerId(), breakfast),
            account.token(),
            Map.of("name", "早餐", "parentId", bus));

    http.assertError(response, 422, "CAT_DEPTH_EXCEEDED");
    assertThat(categoryByName(listAll(account).items(), "早餐").parentId()).isEqualTo(dining);
  }

  @Test
  @DisplayName("编辑改名并挪到已有同名分类的父分类下：422 CAT_NAME_DUPLICATE，分类不变（CAT-I39）")
  void updateIntoDuplicateNameIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID traffic = presetId(account.ledgerId(), "交通");
    createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining));
    UUID shuttle =
        createCategory(account, Map.of("type", "EXPENSE", "name", "早班车", "parentId", traffic)).id();

    HttpResponse<String> response =
        http.putJson(
            categoryPath(account.ledgerId(), shuttle),
            account.token(),
            Map.of("name", "早餐", "parentId", dining));

    http.assertError(response, 422, "CAT_NAME_DUPLICATE");
    CategoryResponse unchanged = categoryByName(listAll(account).items(), "早班车");
    assertThat(unchanged.parentId()).isEqualTo(traffic);
    assertThat(unchanged.name()).isEqualTo("早班车");
  }

  @Test
  @DisplayName("编辑的新父分类在别的账本：422 CAT_PARENT_NOT_USABLE（CAT-I40）")
  void updateWithParentFromOtherLedgerIsRejected() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(zhang, Map.of("type", "INCOME", "name", "咖啡")).id();
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();

    HttpResponse<String> response =
        http.putJson(
            categoryPath(zhang.ledgerId(), coffee),
            zhang.token(),
            Map.of("name", "咖啡", "parentId", partTime));

    http.assertError(response, 422, "CAT_PARENT_NOT_USABLE");
  }

  // ---------------------------------------------------------------- F3-I01：父分类已隐藏时新增、挪入

  @Test
  @DisplayName("在已隐藏的分类下新增、挪入：都是 422 CAT_PARENT_NOT_USABLE，分类没有变化（F3-I01）")
  void createAndMoveUnderHiddenParentAreRejected() throws Exception {
    // F3-I01（决策 17；F-003 测试与验收遗留第 4 条）：前端的选择里没有已隐藏的分类，直接调接口才做得到这条路。
    // 已隐藏的预置分类照 CAT-I21 的前置造（分类建好之后走 hide 接口）
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    hide(account, coffee);
    UUID soymilk = createCategory(account, Map.of("type", "EXPENSE", "name", "豆浆")).id();
    int before = listAll(account).items().size();

    HttpResponse<String> created =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "咖啡豆", "parentId", coffee));
    HttpResponse<String> moved =
        http.putJson(
            categoryPath(account.ledgerId(), soymilk),
            account.token(),
            Map.of("name", "豆浆", "parentId", coffee));

    http.assertError(created, 422, "CAT_PARENT_NOT_USABLE");
    http.assertError(moved, 422, "CAT_PARENT_NOT_USABLE");
    // 分类没有变化：没有多出来的分类，豆浆还是一级
    assertThat(listAll(account).items()).hasSize(before);
    assertThat(categoryByName(listAll(account).items(), "豆浆").parentId()).isNull();
  }

  @Test
  @DisplayName("编辑提升为一级：父分类、图标清掉，排序是一级里现有最大值加 1（CAT-I41）")
  void promoteToTopLevelClearsParentAndIcon() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID morningTea =
        createCategory(
                account,
                Map.of("type", "EXPENSE", "name", "早茶", "parentId", dining, "icon", "coffee"))
            .id();

    CategoryResponse body = updateCategory(account, morningTea, Map.of("name", "早茶"));

    assertThat(body.parentId()).isNull();
    assertThat(body.icon()).isNull();
    assertThat(body.sortOrder()).isEqualTo(30);
  }

  @Test
  @DisplayName("已隐藏的也能编辑，状态还是已隐藏（CAT-I42）")
  void updateHiddenCategoryKeepsHidden() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    hide(account, coffee);

    CategoryResponse body =
        updateCategory(account, coffee, Map.of("name", "咖啡", "principalFlow", true));

    assertThat(body.status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(body.isPrincipalFlow()).isTrue();
  }

  @Test
  @DisplayName("预置分类可以改名，预置标记不变（CAT-I43）")
  void renamePresetCategory() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID pet = presetId(account.ledgerId(), "宠物");

    CategoryResponse body = updateCategory(account, pet, Map.of("name", "猫粮"));

    assertThat(body.name()).isEqualTo("猫粮");
    assertThat(body.isPreset()).isTrue();
  }

  @Test
  @DisplayName("编辑时请求里带 type：被忽略，类型不变（CAT-I47）")
  void updateIgnoresTypeInRequest() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();

    CategoryResponse body = updateCategory(account, coffee, Map.of("name", "咖啡", "type", "INCOME"));

    assertThat(body.type()).isEqualTo(CategoryType.EXPENSE);
  }

  @Test
  @DisplayName("编辑不存在的分类：404（CAT-I49）")
  void updateRandomIdIsNotFound() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.putJson(
            categoryPath(account.ledgerId(), UUID.randomUUID()),
            account.token(),
            Map.of("name", "咖啡"));

    http.assertError(response, 404, "NOT_FOUND");
  }

  // ---------------------------------------------------------------- 2.4 hide 和 unhide

  @Test
  @DisplayName("没有登录和必须先改密码时，隐藏分别是 401、403（CAT-I55、I56）")
  void hideRequiresLoginAndPasswordChange() throws Exception {
    HttpResponse<String> withoutLogin =
        http.postNoBody(hidePath(UUID.randomUUID(), UUID.randomUUID()), null, Map.of());
    http.assertError(withoutLogin, 401, "UNAUTHORIZED");

    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix(), true);
    HttpResponse<String> withTemporaryPassword =
        http.postNoBody(hidePath(account.ledgerId(), UUID.randomUUID()), account.token(), Map.of());
    http.assertError(withTemporaryPassword, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("隐藏别的账本的分类：404，那个分类仍是正常（CAT-I57）")
  void hideCategoryInOthersLedgerIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();

    HttpResponse<String> response =
        http.postNoBody(hidePath(zhang.ledgerId(), partTime), zhang.token(), Map.of());

    http.assertError(response, 404, "NOT_FOUND");
    assertThat(categoryByName(listAll(li).items(), "兼职").status()).isEqualTo(CategoryStatus.ACTIVE);
  }

  @Test
  @DisplayName("隐藏有交易的自定义分类：状态已隐藏；不带参数的列表里没有它，带参数的有；流水和余额不受影响（CAT-I58）")
  void hideCustomCategoryWithTransaction() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    Transaction expense =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "12.50", DEC_26);
    BigDecimal balanceBefore = balanceOf(account, cash.getId());

    HttpResponse<String> response =
        http.postNoBody(hidePath(account.ledgerId(), coffee), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(200);
    CategoryResponse body = http.read(response, CategoryResponse.class);
    assertThat(body.status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(listActive(account).items())
        .noneSatisfy(item -> assertThat(item.name()).isEqualTo("咖啡"));
    assertThat(categoryByName(listAll(account).items(), "咖啡").status())
        .isEqualTo(CategoryStatus.HIDDEN);
    TransactionListResponse transactions = listTransactions(account);
    assertThat(transactions.items()).hasSize(1);
    assertThat(transactions.items().getFirst().categoryName()).isEqualTo("咖啡");
    assertThat(balanceOf(account, cash.getId())).isEqualByComparingTo(balanceBefore);
    assertThat(expense.getCategoryId()).contains(coffee);
  }

  @Test
  @DisplayName("隐藏预置分类：状态已隐藏，预置标记不变（CAT-I59）")
  void hidePresetCategory() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID pet = presetId(account.ledgerId(), "宠物");

    CategoryResponse body = hide(account, pet);

    assertThat(body.status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(body.isPreset()).isTrue();
  }

  @Test
  @DisplayName("隐藏还有状态正常下级的分类：422 CAT_HAS_CHILDREN，消息里写先处理下级，分类不变（CAT-I60）")
  void hideWithActiveChildIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining));

    HttpResponse<String> response =
        http.postNoBody(hidePath(account.ledgerId(), dining), account.token(), Map.of());

    ErrorResponse body = http.assertError(response, 422, "CAT_HAS_CHILDREN");
    assertThat(body.message()).contains("先处理下级");
    assertThat(categoryByName(listAll(account).items(), "餐饮").status())
        .isEqualTo(CategoryStatus.ACTIVE);
  }

  @Test
  @DisplayName("隐藏只有已隐藏下级的分类：200，下级不变（CAT-I61）")
  void hideWithOnlyHiddenChildSucceeds() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID midnightSnack =
        createCategory(account, Map.of("type", "EXPENSE", "name", "夜宵", "parentId", dining)).id();
    hide(account, midnightSnack);

    CategoryResponse body = hide(account, dining);

    assertThat(body.status()).isEqualTo(CategoryStatus.HIDDEN);
    CategoryResponse child = categoryByName(listAll(account).items(), "夜宵");
    assertThat(child.status()).isEqualTo(CategoryStatus.HIDDEN);
    assertThat(child.parentId()).isEqualTo(dining);
  }

  @Test
  @DisplayName("已隐藏的再隐藏：200，状态还是已隐藏（CAT-I62）")
  void hideAlreadyHiddenIsIdempotent() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    hide(account, coffee);

    HttpResponse<String> again =
        http.postNoBody(hidePath(account.ledgerId(), coffee), account.token(), Map.of());

    assertThat(again.statusCode()).isEqualTo(200);
    assertThat(http.read(again, CategoryResponse.class).status()).isEqualTo(CategoryStatus.HIDDEN);
  }

  @Test
  @DisplayName("没有登录和必须先改密码时，取消隐藏分别是 401、403（CAT-I70、I71）")
  void unhideRequiresLoginAndPasswordChange() throws Exception {
    HttpResponse<String> withoutLogin =
        http.postNoBody(unhidePath(UUID.randomUUID(), UUID.randomUUID()), null, Map.of());
    http.assertError(withoutLogin, 401, "UNAUTHORIZED");

    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix(), true);
    HttpResponse<String> withTemporaryPassword =
        http.postNoBody(
            unhidePath(account.ledgerId(), UUID.randomUUID()), account.token(), Map.of());
    http.assertError(withTemporaryPassword, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("取消隐藏别的账本的分类：404（CAT-I72）")
  void unhideCategoryInOthersLedgerIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();

    HttpResponse<String> response =
        http.postNoBody(unhidePath(zhang.ledgerId(), partTime), zhang.token(), Map.of());

    http.assertError(response, 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("取消隐藏一级分类：状态恢复；列表里又有它；记账又能选它（CAT-I73）")
  void unhideRestoresCategory() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    hide(account, coffee);

    HttpResponse<String> response =
        http.postNoBody(unhidePath(account.ledgerId(), coffee), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(http.read(response, CategoryResponse.class).status())
        .isEqualTo(CategoryStatus.ACTIVE);
    assertThat(listActive(account).items())
        .anySatisfy(item -> assertThat(item.name()).isEqualTo("咖啡"));
    HttpResponse<String> recorded =
        postTransaction(
            account,
            Map.of(
                "type", "EXPENSE",
                "amount", "12.50",
                "accountId", cash.getId(),
                "categoryId", coffee,
                "transactionDate", "2026-12-26"));
    assertThat(recorded.statusCode()).isEqualTo(201);
  }

  @Test
  @DisplayName("取消隐藏父分类已隐藏的下级：422 CAT_PARENT_HIDDEN，消息里写先取消隐藏父分类，状态不变（CAT-I74）")
  void unhideWithHiddenParentIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID breakfast =
        createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining)).id();
    hide(account, breakfast);
    hide(account, dining);

    HttpResponse<String> response =
        http.postNoBody(unhidePath(account.ledgerId(), breakfast), account.token(), Map.of());

    ErrorResponse body = http.assertError(response, 422, "CAT_PARENT_HIDDEN");
    assertThat(body.message()).contains("先取消隐藏父分类");
    assertThat(categoryByName(listAll(account).items(), "早餐").status())
        .isEqualTo(CategoryStatus.HIDDEN);
  }

  @Test
  @DisplayName("已正常的再取消隐藏：200，状态还是正常（CAT-I75）")
  void unhideAlreadyActiveIsIdempotent() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();

    HttpResponse<String> response =
        http.postNoBody(unhidePath(account.ledgerId(), coffee), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(http.read(response, CategoryResponse.class).status())
        .isEqualTo(CategoryStatus.ACTIVE);
  }

  @Test
  @DisplayName("取消隐藏不存在的分类：404（CAT-I76）")
  void unhideRandomIdIsNotFound() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.postNoBody(
            unhidePath(account.ledgerId(), UUID.randomUUID()), account.token(), Map.of());

    http.assertError(response, 404, "NOT_FOUND");
  }

  // ---------------------------------------------------------------- 标记变了的重算和隐藏之后记账（FS-TXN-02 处理逻辑第
  // 7 步）

  @Test
  @DisplayName("本金往来标记改成真：名下的交易（含已删除未清除的）本金金额等于金额，别的分类不受影响（CAT-I44）")
  void updatePrincipalFlowToTrueRecalculatesTransactions() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID traffic = presetId(account.ledgerId(), "交通");
    Transaction first =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "10.00", DEC_26);
    Transaction second =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "20.00", DEC_26);
    Transaction deletedOne =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "30.00", DEC_26);
    deletedOne.delete(Instant.now(clock), account.userId());
    transactionRepository.save(deletedOne);
    Transaction onTraffic =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), traffic, "5.00", DEC_26);

    CategoryResponse body =
        updateCategory(account, coffee, Map.of("name", "咖啡", "principalFlow", true));

    assertThat(body.isPrincipalFlow()).isTrue();
    // 咖啡名下 3 笔（含已删除的那笔）本金金额等于金额
    assertThat(transactionDetail(account, first.getId()).principalAmount())
        .isEqualByComparingTo("10.00");
    assertThat(transactionDetail(account, second.getId()).principalAmount())
        .isEqualByComparingTo("20.00");
    Optional<Transaction> deleted =
        transactionRepository.findByLedgerIdAndId(account.ledgerId(), deletedOne.getId());
    assertThat(deleted).isPresent();
    assertThat(deleted.get().getPrincipalAmount())
        .hasValueSatisfying(amount -> assertThat(amount).isEqualByComparingTo("30.00"));
    // 未删除的两笔在流水列表里带本金
    TransactionListResponse transactions = listTransactions(account);
    assertThat(transactions.items())
        .filteredOn(item -> item.categoryId().equals(coffee))
        .allSatisfy(item -> assertThat(item.isPrincipalFlow()).isTrue());
    // 交通名下那一笔不受影响
    assertThat(transactionDetail(account, onTraffic.getId()).principalAmount()).isNull();
    assertThat(transactionDetail(account, onTraffic.getId()).isPrincipalFlow()).isFalse();
  }

  @Test
  @DisplayName("本金往来标记改成假（不带 principalFlow，整体替换）：名下交易的本金金额置空（CAT-I45）")
  void updatePrincipalFlowToFalseClearsTransactions() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee =
        createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡", "principalFlow", true))
            .id();
    Transaction first =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "10.00", DEC_26);
    Transaction second =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "20.00", DEC_26);

    CategoryResponse body = updateCategory(account, coffee, Map.of("name", "咖啡"));

    assertThat(body.isPrincipalFlow()).isFalse();
    assertThat(transactionDetail(account, first.getId()).principalAmount()).isNull();
    assertThat(transactionDetail(account, second.getId()).principalAmount()).isNull();
    assertThat(listTransactions(account).items())
        .allSatisfy(item -> assertThat(item.isPrincipalFlow()).isFalse());
  }

  @Test
  @DisplayName("被动收入标记变了不动交易：名下交易的各个字段不变（CAT-I46）")
  void updatePassiveIncomeDoesNotTouchTransactions() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    // 稿费不是预置分类（预置的收入里没有它）：走接口建，被动收入缺省假
    UUID royalty = createCategory(account, Map.of("type", "INCOME", "name", "稿费")).id();
    Transaction income =
        testAccounts.recordIncome(
            account.ledgerId(), account.userId(), cash.getId(), royalty, "500.00", DEC_26);
    TransactionResponse before = transactionDetail(account, income.getId());

    CategoryResponse body =
        updateCategory(account, royalty, Map.of("name", "稿费", "passiveIncome", true));

    assertThat(body.isPassiveIncome()).isTrue();
    TransactionResponse after = transactionDetail(account, income.getId());
    assertThat(after).isEqualTo(before);
  }

  @Test
  @DisplayName("记一笔到已隐藏的分类：422 TXN_CATEGORY_NOT_USABLE（CAT-I63）")
  void recordExpenseToHiddenCategoryIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    hide(account, coffee);

    HttpResponse<String> response =
        postTransaction(
            account,
            Map.of(
                "type", "EXPENSE",
                "amount", "12.50",
                "accountId", cash.getId(),
                "categoryId", coffee,
                "transactionDate", "2026-12-26"));

    http.assertError(response, 422, "TXN_CATEGORY_NOT_USABLE");
  }

  @Test
  @DisplayName("最近使用的分类被隐藏之后，记账默认的分类退回为空，账户照旧（CAT-I64）")
  void hiddenLastUsedCategoryMeansNullDefault() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    testAccounts.recordExpense(
        account.ledgerId(), account.userId(), cash.getId(), coffee, "12.50", DEC_26);
    hide(account, coffee);

    HttpResponse<String> defaults = http.get(defaultsPath(account.ledgerId()), account.token());

    assertThat(defaults.statusCode()).isEqualTo(200);
    TransactionDefaultsResponse body = http.read(defaults, TransactionDefaultsResponse.class);
    assertThat(body.expense().categoryId()).isNull();
    assertThat(body.expense().accountId()).isEqualTo(cash.getId());
  }

  @Test
  @DisplayName("编辑一笔分类已隐藏的流水：只改备注、分类原样带回，分类还是它（CAT-I65）")
  void editTransactionKeepingHiddenCategory() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    Transaction expense =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "12.50", DEC_26);
    hide(account, coffee);

    HttpResponse<String> response =
        http.putJson(
            transactionPath(account.ledgerId(), expense.getId()),
            account.token(),
            Map.of(
                "type", "EXPENSE",
                "amount", "12.50",
                "accountId", cash.getId(),
                "categoryId", coffee,
                "transactionDate", "2026-12-26",
                "note", "改过"));

    assertThat(response.statusCode()).isEqualTo(200);
    TransactionResponse body = http.read(response, TransactionResponse.class);
    assertThat(body.categoryId()).isEqualTo(coffee);
    assertThat(body.note()).isEqualTo("改过");
  }

  // ---------------------------------------------------------------- 2.6 merge

  @Test
  @DisplayName("没有登录和必须先改密码时，合并分别是 401、403（CAT-I80、I81）")
  void mergeRequiresLoginAndPasswordChange() throws Exception {
    HttpResponse<String> withoutLogin =
        http.postJson(
            mergePath(UUID.randomUUID(), UUID.randomUUID()),
            null,
            Map.of("targetId", UUID.randomUUID()));
    http.assertError(withoutLogin, 401, "UNAUTHORIZED");

    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix(), true);
    HttpResponse<String> withTemporaryPassword =
        http.postJson(
            mergePath(account.ledgerId(), UUID.randomUUID()),
            account.token(),
            Map.of("targetId", UUID.randomUUID()));
    http.assertError(withTemporaryPassword, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("合并别的账本的来源分类：404，那个账本没有变化（CAT-I82）")
  void mergeSourceInOthersLedgerIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();

    HttpResponse<String> response =
        http.postJson(
            mergePath(zhang.ledgerId(), partTime),
            zhang.token(),
            Map.of("targetId", presetId(zhang.ledgerId(), "工资收入")));

    http.assertError(response, 404, "NOT_FOUND");
    assertThat(categoryByName(listAll(li).items(), "兼职").status()).isEqualTo(CategoryStatus.ACTIVE);
  }

  @Test
  @DisplayName("合并改归并按目标的标记重算：3 笔（含已删除未清除的）都归目标、本金金额等于金额，来源已隐藏（CAT-I83）")
  void mergeMovesTransactionsAndRecalculates() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID dining = presetId(account.ledgerId(), "餐饮");
    Transaction first =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "10.00", DEC_26);
    Transaction second =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "20.00", DEC_26);
    Transaction third =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "30.00", DEC_26);
    // 第三笔删除未清除（FS-TXN-06 的逻辑删除，不经接口，照 TransactionDefaultsIntegrationTest 的做法）
    third.delete(Instant.now(clock), account.userId());
    transactionRepository.save(third);
    // 目标的本金往来标记改成真
    updateCategory(account, dining, Map.of("name", "餐饮", "principalFlow", true));

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), coffee), account.token(), Map.of("targetId", dining));

    assertThat(response.statusCode()).isEqualTo(200);
    CategoryResponse source = http.read(response, CategoryResponse.class);
    assertThat(source.id()).isEqualTo(coffee);
    assertThat(source.status()).isEqualTo(CategoryStatus.HIDDEN);
    // 3 笔都改归餐饮，本金金额等于金额（含已删除的那笔，从仓储读）
    TransactionResponse firstBody = transactionDetail(account, first.getId());
    assertThat(firstBody.categoryId()).isEqualTo(dining);
    assertThat(firstBody.principalAmount()).isEqualByComparingTo("10.00");
    TransactionResponse secondBody = transactionDetail(account, second.getId());
    assertThat(secondBody.categoryId()).isEqualTo(dining);
    assertThat(secondBody.principalAmount()).isEqualByComparingTo("20.00");
    Optional<Transaction> deleted =
        transactionRepository.findByLedgerIdAndId(account.ledgerId(), third.getId());
    assertThat(deleted).isPresent();
    assertThat(deleted.get().getCategoryId()).contains(dining);
    assertThat(deleted.get().getPrincipalAmount())
        .hasValueSatisfying(amount -> assertThat(amount).isEqualByComparingTo("30.00"));
    // 流水列表里未删除的两笔分类名称是餐饮、带本金
    TransactionListResponse transactions = listTransactions(account);
    assertThat(transactions.items()).hasSize(2);
    assertThat(transactions.items())
        .allSatisfy(item -> {
          assertThat(item.categoryName()).isEqualTo("餐饮");
          assertThat(item.isPrincipalFlow()).isTrue();
        });
    // 目标餐饮不变（状态正常）
    assertThat(categoryByName(listAll(account).items(), "餐饮").status())
        .isEqualTo(CategoryStatus.ACTIVE);
  }

  @Test
  @DisplayName("预置分类可以作为合并的来源：200，来源已隐藏（CAT-I84）")
  void mergeWithPresetSource() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID pet = presetId(account.ledgerId(), "宠物");
    UUID other = presetId(account.ledgerId(), "其他支出");

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), pet), account.token(), Map.of("targetId", other));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(http.read(response, CategoryResponse.class).status())
        .isEqualTo(CategoryStatus.HIDDEN);
  }

  @Test
  @DisplayName("预置分类可以作为合并的目标：200，目标不变、来源已隐藏（CAT-I84a）")
  void mergeWithPresetTarget() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID pet = presetId(account.ledgerId(), "宠物");

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), coffee), account.token(), Map.of("targetId", pet));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(categoryByName(listAll(account).items(), "咖啡").status())
        .isEqualTo(CategoryStatus.HIDDEN);
    assertThat(categoryByName(listAll(account).items(), "宠物").status())
        .isEqualTo(CategoryStatus.ACTIVE);
  }

  @Test
  @DisplayName("合并目标和来源类型不一致：422 CAT_MERGE_TARGET_INVALID，消息写明类型不一致（CAT-I85）")
  void mergeWithTypeMismatchIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID salary = presetId(account.ledgerId(), "工资收入");

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), coffee), account.token(), Map.of("targetId", salary));

    ErrorResponse body = http.assertError(response, 422, "CAT_MERGE_TARGET_INVALID");
    assertThat(body.message()).contains("类型不一致");
  }

  @Test
  @DisplayName("合并目标是自己：422 CAT_MERGE_TARGET_INVALID（CAT-I86）")
  void mergeWithSelfAsTargetIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), coffee), account.token(), Map.of("targetId", coffee));

    http.assertError(response, 422, "CAT_MERGE_TARGET_INVALID");
  }

  @Test
  @DisplayName("来源没有状态正常的直接下级时，目标是保持正常的下级：422 CAT_MERGE_TARGET_INVALID，消息写明不能是下级（CAT-I87）")
  void mergeWithActiveDescendantAsTargetIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID breakfast =
        createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining)).id();
    UUID soymilk =
        createCategory(account, Map.of("type", "EXPENSE", "name", "豆浆", "parentId", breakfast))
            .id();
    // 隐藏中间那级（早餐），让来源餐饮没有状态正常的直接下级；目标豆浆保持正常。
    // 早餐名下有正常的豆浆，隐藏接口会按 CAT_HAS_CHILDREN 拦（那是 CAT-I60 的情形），
    // 前置的这个状态走聚合加仓储直接落库（照 CategoryEndpointsIntegrationTest 的造数做法）
    Category breakfastCategory =
        categoryRepository.findAllByLedgerId(account.ledgerId()).stream()
            .filter(candidate -> candidate.getId().equals(breakfast))
            .findFirst()
            .orElseThrow();
    breakfastCategory.hide(Instant.now(clock));
    categoryRepository.save(breakfastCategory);

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), dining), account.token(), Map.of("targetId", soymilk));

    ErrorResponse body = http.assertError(response, 422, "CAT_MERGE_TARGET_INVALID");
    // 目标是正常状态才走到“是下级”的分支；目标要是已隐藏的，报的是“已隐藏”，那是 CAT-I88
    assertThat(body.message()).contains("下级");
    assertThat(categoryByName(listAll(account).items(), "餐饮").status())
        .isEqualTo(CategoryStatus.ACTIVE);
  }

  @Test
  @DisplayName("合并目标是已隐藏的分类：422 CAT_MERGE_TARGET_INVALID，消息写明要状态正常的（CAT-I88）")
  void mergeWithHiddenTargetIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID pet = presetId(account.ledgerId(), "宠物");
    hide(account, pet);

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), coffee), account.token(), Map.of("targetId", pet));

    ErrorResponse body = http.assertError(response, 422, "CAT_MERGE_TARGET_INVALID");
    assertThat(body.message()).contains("状态正常");
  }

  @Test
  @DisplayName("合并目标是别的账本的分类或随机标识：都是 422 CAT_MERGE_TARGET_INVALID，没有变化（CAT-I89）")
  void mergeWithTargetOutsideLedgerIsRejected() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(zhang, Map.of("type", "INCOME", "name", "咖啡")).id();
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();

    HttpResponse<String> fromOtherLedger =
        http.postJson(
            mergePath(zhang.ledgerId(), coffee), zhang.token(), Map.of("targetId", partTime));
    HttpResponse<String> random =
        http.postJson(
            mergePath(zhang.ledgerId(), coffee),
            zhang.token(),
            Map.of("targetId", UUID.randomUUID()));

    http.assertError(fromOtherLedger, 422, "CAT_MERGE_TARGET_INVALID");
    http.assertError(random, 422, "CAT_MERGE_TARGET_INVALID");
    assertThat(categoryByName(listAll(zhang).items(), "咖啡").status())
        .isEqualTo(CategoryStatus.ACTIVE);
  }

  @Test
  @DisplayName("合并还有状态正常下级的来源：422 CAT_HAS_CHILDREN（CAT-I90）")
  void mergeWithActiveChildIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID traffic = presetId(account.ledgerId(), "交通");
    createCategory(account, Map.of("type", "EXPENSE", "name", "早餐", "parentId", dining));

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), dining), account.token(), Map.of("targetId", traffic));

    http.assertError(response, 422, "CAT_HAS_CHILDREN");
  }

  @Test
  @DisplayName("合并只有已隐藏下级的来源：200，下级的父分类和状态不变（CAT-I91）")
  void mergeWithOnlyHiddenChildSucceeds() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID dining = presetId(account.ledgerId(), "餐饮");
    UUID traffic = presetId(account.ledgerId(), "交通");
    UUID midnightSnack =
        createCategory(account, Map.of("type", "EXPENSE", "name", "夜宵", "parentId", dining)).id();
    hide(account, midnightSnack);

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), dining), account.token(), Map.of("targetId", traffic));

    assertThat(response.statusCode()).isEqualTo(200);
    CategoryResponse source = http.read(response, CategoryResponse.class);
    assertThat(source.status()).isEqualTo(CategoryStatus.HIDDEN);
    CategoryResponse child = categoryByName(listAll(account).items(), "夜宵");
    assertThat(child.parentId()).isEqualTo(dining);
    assertThat(child.status()).isEqualTo(CategoryStatus.HIDDEN);
  }

  @Test
  @DisplayName("已隐藏、没有下级的分类也能合并：200（CAT-I92）")
  void mergeHiddenSourceWithoutChildrenSucceeds() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID dining = presetId(account.ledgerId(), "餐饮");
    hide(account, coffee);

    HttpResponse<String> response =
        http.postJson(
            mergePath(account.ledgerId(), coffee), account.token(), Map.of("targetId", dining));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(http.read(response, CategoryResponse.class).status())
        .isEqualTo(CategoryStatus.HIDDEN);
  }

  @Test
  @DisplayName("合并之后记账的默认分类跟着走：最近一笔支出归了目标，默认分类是目标（CAT-I93）")
  void mergeUpdatesTransactionDefaults() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID dining = presetId(account.ledgerId(), "餐饮");
    testAccounts.recordExpense(
        account.ledgerId(), account.userId(), cash.getId(), coffee, "12.50", DEC_26);

    assertThat(
            http.postJson(
                    mergePath(account.ledgerId(), coffee),
                    account.token(),
                    Map.of("targetId", dining))
                .statusCode())
        .isEqualTo(200);

    HttpResponse<String> defaults = http.get(defaultsPath(account.ledgerId()), account.token());
    assertThat(defaults.statusCode()).isEqualTo(200);
    TransactionDefaultsResponse body = http.read(defaults, TransactionDefaultsResponse.class);
    assertThat(body.expense().categoryId()).isEqualTo(dining);
  }

  // ---------------------------------------------------------------- 2.7 delete

  @Test
  @DisplayName("没有登录和必须先改密码时，删除分别是 401、403（CAT-I97、I98）")
  void deleteRequiresLoginAndPasswordChange() throws Exception {
    HttpResponse<String> withoutLogin =
        http.delete(categoryPath(UUID.randomUUID(), UUID.randomUUID()), null, Map.of());
    http.assertError(withoutLogin, 401, "UNAUTHORIZED");

    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix(), true);
    HttpResponse<String> withTemporaryPassword =
        http.delete(categoryPath(account.ledgerId(), UUID.randomUUID()), account.token(), Map.of());
    http.assertError(withTemporaryPassword, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  @Test
  @DisplayName("删除别的账本的分类：404，那个分类还在（CAT-I99）")
  void deleteCategoryInOthersLedgerIsNotFound() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();

    HttpResponse<String> response =
        http.delete(categoryPath(zhang.ledgerId(), partTime), zhang.token(), Map.of());

    http.assertError(response, 404, "NOT_FOUND");
    assertThat(listAll(li).items()).anySatisfy(item -> assertThat(item.name()).isEqualTo("兼职"));
  }

  @Test
  @DisplayName("删除没有交易、没有下级的自定义分类：204，列表里没有它（CAT-I100）")
  void deleteCustomCategoryWithoutTransactions() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();

    HttpResponse<String> response =
        http.delete(categoryPath(account.ledgerId(), coffee), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(listAll(account).items())
        .noneSatisfy(item -> assertThat(item.name()).isEqualTo("咖啡"));
  }

  @Test
  @DisplayName("删除名下有交易的分类（含已删除未清除的）：422 CAT_HAS_TRANSACTIONS，分类都还在（CAT-I101）")
  void deleteWithTransactionsIsRejected() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    // 名下只有未删除交易的那一个用自定义的分类（用例表写的是预置的 交通，但按补充说明的检查次序
    // 预置的先拦，得到的是 CAT_PRESET——见报告里“用例和设计对不上”的一节），规则本身相同
    UUID takeaway = createCategory(account, Map.of("type", "EXPENSE", "name", "外卖")).id();
    Transaction deletedOne =
        testAccounts.recordExpense(
            account.ledgerId(), account.userId(), cash.getId(), coffee, "12.50", DEC_26);
    deletedOne.delete(Instant.now(clock), account.userId());
    transactionRepository.save(deletedOne);
    testAccounts.recordExpense(
        account.ledgerId(), account.userId(), cash.getId(), takeaway, "20.00", DEC_26);

    HttpResponse<String> forCoffee =
        http.delete(categoryPath(account.ledgerId(), coffee), account.token(), Map.of());
    HttpResponse<String> forTakeaway =
        http.delete(categoryPath(account.ledgerId(), takeaway), account.token(), Map.of());

    http.assertError(forCoffee, 422, "CAT_HAS_TRANSACTIONS");
    http.assertError(forTakeaway, 422, "CAT_HAS_TRANSACTIONS");
    assertThat(listAll(account).items())
        .anySatisfy(item -> assertThat(item.name()).isEqualTo("咖啡"));
    assertThat(listAll(account).items())
        .anySatisfy(item -> assertThat(item.name()).isEqualTo("外卖"));
  }

  @Test
  @DisplayName("删除预置分类：422 CAT_PRESET，分类还在（CAT-I102）")
  void deletePresetCategoryIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID pet = presetId(account.ledgerId(), "宠物");

    HttpResponse<String> response =
        http.delete(categoryPath(account.ledgerId(), pet), account.token(), Map.of());

    http.assertError(response, 422, "CAT_PRESET");
    assertThat(listAll(account).items())
        .anySatisfy(item -> assertThat(item.name()).isEqualTo("宠物"));
  }

  @Test
  @DisplayName("删除只有已隐藏下级的分类：422 CAT_HAS_CHILDREN，分类还在（CAT-I103）")
  void deleteWithHiddenChildIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID tea = createCategory(account, Map.of("type", "EXPENSE", "name", "茶")).id();
    UUID leaf =
        createCategory(account, Map.of("type", "EXPENSE", "name", "茶叶", "parentId", tea)).id();
    hide(account, leaf);

    HttpResponse<String> response =
        http.delete(categoryPath(account.ledgerId(), tea), account.token(), Map.of());

    http.assertError(response, 422, "CAT_HAS_CHILDREN");
    assertThat(listAll(account).items()).anySatisfy(item -> assertThat(item.name()).isEqualTo("茶"));
  }

  @Test
  @DisplayName("删除不存在的分类：404（CAT-I104）")
  void deleteRandomIdIsNotFound() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());

    HttpResponse<String> response =
        http.delete(categoryPath(account.ledgerId(), UUID.randomUUID()), account.token(), Map.of());

    http.assertError(response, 404, "NOT_FOUND");
  }

  @Test
  @DisplayName("删除之后名称可以再用：删除 204，再建同名 201（CAT-I105）")
  void nameIsReusableAfterDelete() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();

    HttpResponse<String> deleted =
        http.delete(categoryPath(account.ledgerId(), coffee), account.token(), Map.of());
    HttpResponse<String> recreated =
        http.postJson(
            categoriesPath(account.ledgerId()),
            account.token(),
            Map.of("type", "EXPENSE", "name", "咖啡"));

    assertThat(deleted.statusCode()).isEqualTo(204);
    assertThat(recreated.statusCode()).isEqualTo(201);
  }

  // ---------------------------------------------------------------- CAT-I51：别人的账本，六个写接口都是 403

  @Test
  @DisplayName("别人的账本：六个写接口都是 403，正文里没有任何分类的字段，账本没有变化（CAT-I51）")
  void allSixWriteEndpointsOnOthersLedgerAreForbidden() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("catw" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("catw" + suffix());
    UUID partTime = createCategory(li, Map.of("type", "INCOME", "name", "兼职")).id();
    UUID liSalary = presetId(li.ledgerId(), "工资收入");

    HttpResponse<String> created =
        http.postJson(
            categoriesPath(li.ledgerId()), zhang.token(), Map.of("type", "EXPENSE", "name", "咖啡"));
    HttpResponse<String> updated =
        http.putJson(categoryPath(li.ledgerId(), partTime), zhang.token(), Map.of("name", "外快"));
    HttpResponse<String> hidden =
        http.postNoBody(hidePath(li.ledgerId(), partTime), zhang.token(), Map.of());
    HttpResponse<String> unhidden =
        http.postNoBody(unhidePath(li.ledgerId(), partTime), zhang.token(), Map.of());
    HttpResponse<String> merged =
        http.postJson(
            mergePath(li.ledgerId(), partTime), zhang.token(), Map.of("targetId", liSalary));
    HttpResponse<String> deleted =
        http.delete(categoryPath(li.ledgerId(), partTime), zhang.token(), Map.of());

    for (HttpResponse<String> response :
        List.of(created, updated, hidden, unhidden, merged, deleted)) {
      http.assertError(response, 403, "FORBIDDEN");
      assertThat(http.bodyKeys(response))
          .as("响应正文里只有统一的四个字段")
          .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    }
    assertThat(listAll(li).items()).hasSize(54);
    CategoryResponse unchanged = categoryByName(listAll(li).items(), "兼职");
    assertThat(unchanged.name()).isEqualTo("兼职");
    assertThat(unchanged.status()).isEqualTo(CategoryStatus.ACTIVE);
  }

  // ---------------------------------------------------------------- 2.8 跨站的写请求

  @Test
  @DisplayName("六个分类的写接口和三个标签的写接口带 Origin 跨站请求都是 403，数据没有变化（CAT-I110）")
  void crossSiteWritesWithOriginAreRejected() throws Exception {
    HttpResponse<String>[] responses =
        crossSiteWrites(Map.of(HttpHeaders.ORIGIN, "https://evil.example"));

    for (HttpResponse<String> response : responses) {
      http.assertError(response, 403, "FORBIDDEN");
    }
  }

  @Test
  @DisplayName("六个分类的写接口和三个标签的写接口带 Sec-Fetch-Site: cross-site 都是 403，数据没有变化（CAT-I111）")
  void crossSiteWritesWithFetchSiteHeaderAreRejected() throws Exception {
    HttpResponse<String>[] responses =
        crossSiteWrites(
            Map.of("Sec-Fetch-Site", "cross-site", HttpHeaders.CONTENT_TYPE, "application/json"));

    for (HttpResponse<String> response : responses) {
      http.assertError(response, 403, "FORBIDDEN");
    }
  }

  /**
   * 对同一个账本把分类的六个写接口和标签的三个写接口各发一个带指定请求头的请求（{@code headers}），
   * 返回按分类的新建、编辑、隐藏、取消隐藏、合并、删除和标签的新增、改名、删除排序的响应数组； 数据有没有变化由调用方核对。
   */
  private HttpResponse<String>[] crossSiteWrites(Map<String, String> headers) throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID dining = presetId(account.ledgerId(), "餐饮");
    TagResponse expenseTag = createTag(account, "可报销");

    HttpResponse<String> created =
        http.postRaw(
            categoriesPath(account.ledgerId()),
            account.token(),
            json(Map.of("type", "EXPENSE", "name", "拿铁")),
            headers);
    HttpResponse<String> updated =
        http.putRaw(
            categoryPath(account.ledgerId(), coffee),
            account.token(),
            json(Map.of("name", "咖啡豆")),
            headers);
    HttpResponse<String> hidden =
        http.postNoBody(hidePath(account.ledgerId(), coffee), account.token(), headers);
    HttpResponse<String> unhidden =
        http.postNoBody(unhidePath(account.ledgerId(), coffee), account.token(), headers);
    HttpResponse<String> merged =
        http.postRaw(
            mergePath(account.ledgerId(), coffee),
            account.token(),
            json(Map.of("targetId", dining)),
            headers);
    HttpResponse<String> deleted =
        http.delete(categoryPath(account.ledgerId(), coffee), account.token(), headers);
    HttpResponse<String> tagCreated =
        http.postRaw(
            tagsPath(account.ledgerId()), account.token(), json(Map.of("name", "出差")), headers);
    HttpResponse<String> tagRenamed =
        http.putRaw(
            tagPath(account.ledgerId(), expenseTag.id()),
            account.token(),
            json(Map.of("name", "报销中")),
            headers);
    HttpResponse<String> tagDeleted =
        http.delete(tagPath(account.ledgerId(), expenseTag.id()), account.token(), headers);

    @SuppressWarnings("unchecked")
    HttpResponse<String>[] responses =
        (HttpResponse<String>[])
            new HttpResponse<?>[] {
              created,
              updated,
              hidden,
              unhidden,
              merged,
              deleted,
              tagCreated,
              tagRenamed,
              tagDeleted,
            };
    // 数据没有变化：咖啡还是正常，账本里只有它一个自定义分类；可报销还在、没有多出来的标签
    CategoryResponse unchanged = categoryByName(listAll(account).items(), "咖啡");
    assertThat(unchanged.status()).isEqualTo(CategoryStatus.ACTIVE);
    assertThat(listAll(account).items()).hasSize(54);
    assertThat(listTags(account).items()).extracting(TagResponse::name).containsExactly("可报销");
    return responses;
  }

  // ---------------------------------------------------------------- 并发：合并和记账交错（CAT-I50、I50a，照
  // AccountLockingTest 的做法）

  /** 等被挡住的会话出现的上限和轮询间隔，口径照 AccountLockingTest。 */
  private static final long BLOCKED_SESSION_TIMEOUT_SECONDS = 10;

  private static final long BLOCKED_SESSION_POLL_MILLIS = 50;

  @Test
  @DisplayName("合并进行时来了一笔记到被合并分类上的交易：记账等着合并，合并提交之后被拒（CAT-I50）")
  void recordWaitsForMergeAndIsRejectedAfterItCommits() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID dining = presetId(account.ledgerId(), "餐饮");

    CountDownLatch lockHeld = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    boolean poolTerminated = false;
    try {
      // 甲：测试线程里用 TransactionTemplate 包住合并的应用服务（它的事务加入外层事务），拿到分类的锁之后停在提交前
      Future<?> first =
          pool.submit(() ->
              transactions.execute(status -> {
                categoryService.merge(
                    account.userId(), account.ledgerId(), coffee, new MergeCategoryRequest(dining));
                lockHeld.countDown();
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException("等待放行时被中断", interrupted);
                }
                return null;
              }));
      assertThat(lockHeld.await(10, TimeUnit.SECONDS)).as("事务甲应已拿到分类的锁").isTrue();

      // 乙：另一个线程发 POST /transactions 记一笔支出到咖啡
      Future<HttpResponse<String>> second =
          pool.submit(() ->
              postTransaction(
                  account,
                  Map.of(
                      "type", "EXPENSE",
                      "amount", "12.50",
                      "accountId", cash.getId(),
                      "categoryId", coffee,
                      "transactionDate", "2026-12-26")));

      // 放开甲之前乙没有返回：超时是预期的
      assertThatThrownBy(() -> second.get(500, TimeUnit.MILLISECONDS))
          .as("乙应被甲挡住")
          .isInstanceOf(TimeoutException.class);
      awaitBlockedLockSession();

      release.countDown();
      first.get(10, TimeUnit.SECONDS);
      HttpResponse<String> response = second.get(30, TimeUnit.SECONDS);
      // 甲提交之后乙读到咖啡已隐藏，按原来的规则拒绝
      http.assertError(response, 422, "TXN_CATEGORY_NOT_USABLE");
      assertThat(listTransactions(account).total()).isZero();
    } finally {
      release.countDown();
      pool.shutdownNow();
      try {
        poolTerminated = pool.awaitTermination(30, TimeUnit.SECONDS);
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
    }
    assertThat(poolTerminated).as("线程应收干净").isTrue();
  }

  @Test
  @DisplayName("记账进行时来了一笔合并：合并等着记账，记账提交之后合并把它也改归目标（CAT-I50a）")
  void mergeWaitsForRecordAndRecategorizesItAfterItCommits() throws Exception {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount account = testAccounts.create("catw" + suffix());
    Account cash = createCashAccount(account, "现金A");
    UUID coffee = createCategory(account, Map.of("type", "EXPENSE", "name", "咖啡")).id();
    UUID dining = presetId(account.ledgerId(), "餐饮");
    RecordTransactionRequest request =
        new RecordTransactionRequest(
            TransactionType.EXPENSE,
            new BigDecimal("12.50"),
            cash.getId(),
            null,
            null,
            coffee,
            null,
            DEC_26,
            "午饭",
            null,
            null,
            null,
            null,
            null,
            null,
            null);
    String rawBody =
        json(
            Map.of(
                "type", "EXPENSE",
                "amount", "12.50",
                "accountId", cash.getId(),
                "categoryId", coffee,
                "transactionDate", "2026-12-26",
                "note", "午饭"));
    String key = UUID.randomUUID().toString();
    String path = transactionsPath(account.ledgerId());

    CountDownLatch lockHeld = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    boolean poolTerminated = false;
    try {
      // 乙：测试线程里用 TransactionTemplate 包住记账的应用服务，拿到分类的锁之后停在提交前
      Future<?> second =
          pool.submit(() ->
              transactions.execute(status -> {
                transactionService.record(
                    account.userId(), account.ledgerId(), request, key, "POST", path, rawBody);
                lockHeld.countDown();
                try {
                  release.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException interrupted) {
                  Thread.currentThread().interrupt();
                  throw new IllegalStateException("等待放行时被中断", interrupted);
                }
                return null;
              }));
      assertThat(lockHeld.await(10, TimeUnit.SECONDS)).as("事务乙应已拿到分类的锁").isTrue();

      // 甲：另一个线程发把咖啡合并到餐饮的请求
      Future<HttpResponse<String>> first =
          pool.submit(() ->
              http.postJson(
                  mergePath(account.ledgerId(), coffee),
                  account.token(),
                  Map.of("targetId", dining)));

      // 放开乙之前甲没有返回：超时是预期的
      assertThatThrownBy(() -> first.get(500, TimeUnit.MILLISECONDS))
          .as("甲应被乙挡住")
          .isInstanceOf(TimeoutException.class);
      awaitBlockedLockSession();

      release.countDown();
      second.get(10, TimeUnit.SECONDS);
      HttpResponse<String> merged = first.get(30, TimeUnit.SECONDS);
      // 乙提交之后甲合并成功
      assertThat(merged.statusCode()).isEqualTo(200);
      assertThat(http.read(merged, CategoryResponse.class).status())
          .isEqualTo(CategoryStatus.HIDDEN);
      // 乙记的那一笔也改归餐饮
      TransactionListResponse recorded = listTransactions(account);
      assertThat(recorded.total()).isEqualTo(1);
      assertThat(recorded.items().getFirst().categoryId()).isEqualTo(dining);
    } finally {
      release.countDown();
      pool.shutdownNow();
      try {
        poolTerminated = pool.awaitTermination(30, TimeUnit.SECONDS);
      } catch (InterruptedException interrupted) {
        Thread.currentThread().interrupt();
      }
    }
    assertThat(poolTerminated).as("线程应收干净").isTrue();
  }

  /**
   * 轮询等被挡住的会话出现（口径照 AccountLockingTest）：最多等 {@value BLOCKED_SESSION_TIMEOUT_SECONDS} 秒， 每次查
   * pg_stat_activity，等到 wait_event_type = 'Lock' 且语句含 {@code for no key update} 的会话为止；
   * 等不到才判失败——这是“在等”的运行时证据。
   */
  private void awaitBlockedLockSession() throws InterruptedException {
    long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(BLOCKED_SESSION_TIMEOUT_SECONDS);
    List<String> lockedSessions = List.of();
    while (System.nanoTime() < deadline) {
      lockedSessions =
          jdbcTemplate.queryForList(
              "SELECT pid::text || ' ' || coalesce(wait_event, '') || ' | ' || query"
                  + " FROM pg_stat_activity WHERE wait_event_type = 'Lock'",
              String.class);
      if (lockedSessions.stream().anyMatch(session -> session.contains("for no key update"))) {
        return;
      }
      TimeUnit.MILLISECONDS.sleep(BLOCKED_SESSION_POLL_MILLIS);
    }
    fail(
        BLOCKED_SESSION_TIMEOUT_SECONDS
            + " 秒内没有等到等行锁的会话（wait_event_type = 'Lock'、语句含 for no key update）；当时查到的会话："
            + lockedSessions);
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 走接口新建一个分类并断言是 201，返回响应。 */
  private CategoryResponse createCategory(TestAccounts.TestAccount owner, Map<String, Object> body)
      throws Exception {
    HttpResponse<String> response =
        http.postJson(categoriesPath(owner.ledgerId()), owner.token(), body);
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    return http.read(response, CategoryResponse.class);
  }

  /** 走接口编辑一个分类并断言是 200，返回响应。 */
  private CategoryResponse updateCategory(
      TestAccounts.TestAccount owner, UUID categoryId, Map<String, Object> body) throws Exception {
    HttpResponse<String> response =
        http.putJson(categoryPath(owner.ledgerId(), categoryId), owner.token(), body);
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    return http.read(response, CategoryResponse.class);
  }

  /** 走接口隐藏一个分类并断言是 200，返回响应。 */
  private CategoryResponse hide(TestAccounts.TestAccount owner, UUID categoryId) throws Exception {
    HttpResponse<String> response =
        http.postNoBody(hidePath(owner.ledgerId(), categoryId), owner.token(), Map.of());
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    return http.read(response, CategoryResponse.class);
  }

  /** 走接口取消隐藏一个分类并断言是 200，返回响应。 */
  private CategoryResponse unhide(TestAccounts.TestAccount owner, UUID categoryId)
      throws Exception {
    HttpResponse<String> response =
        http.postNoBody(unhidePath(owner.ledgerId(), categoryId), owner.token(), Map.of());
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    return http.read(response, CategoryResponse.class);
  }

  /** 读自己的分类列表（含已隐藏的）并断言是 200。 */
  private CategoryListResponse listAll(TestAccounts.TestAccount owner) throws Exception {
    HttpResponse<String> response =
        http.get(categoriesPath(owner.ledgerId()) + "?includeHidden=true", owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, CategoryListResponse.class);
  }

  /** 读自己的分类列表（只有状态正常的）并断言是 200。 */
  private CategoryListResponse listActive(TestAccounts.TestAccount owner) throws Exception {
    HttpResponse<String> response = http.get(categoriesPath(owner.ledgerId()), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, CategoryListResponse.class);
  }

  /** 列表里第一个指定名称的分类。 */
  private CategoryResponse categoryByName(List<CategoryResponse> items, String name) {
    return items.stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
  }

  /** 账本里第一个指定名称的预置分类（餐饮、交通、工资收入都在预置里）。 */
  private UUID presetId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 造一个现金账户（不经接口，期初 100、期初日期 2026-12-01）。 */
  private Account createCashAccount(TestAccounts.TestAccount owner, String name) {
    return testAccounts.createAccount(
        owner.ledgerId(), owner.userId(), name, AccountType.CASH, null, "100", OPENING_DEC_1);
  }

  /** 走接口记一笔（带幂等键的 POST /transactions），原样返回响应。 */
  private HttpResponse<String> postTransaction(
      TestAccounts.TestAccount owner, Map<String, Object> body) throws Exception {
    return http.postRaw(
        transactionsPath(owner.ledgerId()),
        owner.token(),
        json(body),
        Map.of(
            HttpHeaders.CONTENT_TYPE,
            "application/json",
            "Idempotency-Key",
            UUID.randomUUID().toString()));
  }

  /** 读流水列表的第一页并断言是 200。 */
  private TransactionListResponse listTransactions(TestAccounts.TestAccount owner)
      throws Exception {
    HttpResponse<String> response = http.get(transactionsPath(owner.ledgerId()), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, TransactionListResponse.class);
  }

  /** 读一笔流水的详情并断言是 200。 */
  private TransactionResponse transactionDetail(TestAccounts.TestAccount owner, UUID transactionId)
      throws Exception {
    HttpResponse<String> response =
        http.get(transactionPath(owner.ledgerId(), transactionId), owner.token());
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    return http.read(response, TransactionResponse.class);
  }

  /** 账户的余额（GET /accounts 的 items 里找）。 */
  private BigDecimal balanceOf(TestAccounts.TestAccount owner, UUID accountId) throws Exception {
    HttpResponse<String> response =
        http.get(
            "/api/v1/ledgers/" + owner.ledgerId() + "/accounts?includeArchived=true",
            owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    Map<String, Object> body =
        objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> items = (List<Map<String, Object>>) body.get("items");
    return new BigDecimal(
        items.stream()
            .filter(item -> ((String) item.get("id")).equals(accountId.toString()))
            .findFirst()
            .orElseThrow()
            .get("balance")
            .toString());
  }

  private String categoriesPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/categories";
  }

  /** 走接口新建一个标签并断言是 201，返回响应（跨站用例的造数用）。 */
  private TagResponse createTag(TestAccounts.TestAccount owner, String name) throws Exception {
    HttpResponse<String> response =
        http.postJson(tagsPath(owner.ledgerId()), owner.token(), Map.of("name", name));
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    return http.read(response, TagResponse.class);
  }

  /** 读自己的标签列表并断言是 200（跨站用例核对数据没有变化用）。 */
  private TagListResponse listTags(TestAccounts.TestAccount owner) throws Exception {
    HttpResponse<String> response = http.get(tagsPath(owner.ledgerId()), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, TagListResponse.class);
  }

  private String tagsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/tags";
  }

  private String tagPath(UUID ledgerId, UUID tagId) {
    return tagsPath(ledgerId) + "/" + tagId;
  }

  private String categoryPath(UUID ledgerId, UUID categoryId) {
    return categoriesPath(ledgerId) + "/" + categoryId;
  }

  private String hidePath(UUID ledgerId, UUID categoryId) {
    return categoryPath(ledgerId, categoryId) + "/hide";
  }

  private String unhidePath(UUID ledgerId, UUID categoryId) {
    return categoryPath(ledgerId, categoryId) + "/unhide";
  }

  private String mergePath(UUID ledgerId, UUID categoryId) {
    return categoryPath(ledgerId, categoryId) + "/merge";
  }

  private String transactionsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transactions";
  }

  private String transactionPath(UUID ledgerId, UUID transactionId) {
    return transactionsPath(ledgerId) + "/" + transactionId;
  }

  private String defaultsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transaction-defaults";
  }
}
