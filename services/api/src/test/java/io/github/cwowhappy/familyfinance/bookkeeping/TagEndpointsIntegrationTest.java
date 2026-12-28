package io.github.cwowhappy.familyfinance.bookkeeping;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import tools.jackson.databind.ObjectMapper;

/**
 * 标签的四个接口（列表、新增、改名、删除）在整条主过滤链上的行为： 401、必须先改密码、跨账本的 403 由过滤器和权限判定给出（设计 2.5 节）， 业务规则对着真实的库核对。 见
 * test-cases/分类与标签.md 第 2.9 节。
 *
 * <p>参数校验（TAG-I06）在独立环境的切片测试里。用例之间互不依赖，各自造数据（用户名加随机后缀）。 列表按名称的拼音序排（决策 17：应用层用 {@code Collator}
 * （{@code Locale.CHINA}）排；F3-U01 的样本 菠菜、苹果、香蕉 分得出拼音序和码点序），TAG-I04 的断言照此写。
 */
@IntegrationTest
class TagEndpointsIntegrationTest extends AbstractIntegrationTest {

  /** 账户造数用的期初日期：交易日期都在它之后。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  /** TAG-I11 里两笔流水的日期：在期初日期之后。 */
  private static final LocalDate DEC_20 = LocalDate.of(2026, 12, 20);

  /** 一个账本最多 50 个标签（FS-SET-02；验收 29）。 */
  private static final int TAG_LIMIT = 50;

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

  // ---------------------------------------------------------------- TAG-I01、I02：登录和必须先改密码

  @Test
  @DisplayName("没有登录时列表、新增、改名、删除都是 401（TAG-I01）")
  void tagsWithoutLoginAreUnauthorized() throws Exception {
    UUID ledgerId = UUID.randomUUID();
    UUID tagId = UUID.randomUUID();

    HttpResponse<String> listed = http.get(tagsPath(ledgerId), null);
    HttpResponse<String> created = http.postJson(tagsPath(ledgerId), null, Map.of("name", "可报销"));
    HttpResponse<String> renamed =
        http.putJson(tagPath(ledgerId, tagId), null, Map.of("name", "报销中"));
    HttpResponse<String> deleted = http.delete(tagPath(ledgerId, tagId), null, Map.of());

    http.assertError(listed, 401, "UNAUTHORIZED");
    http.assertError(created, 401, "UNAUTHORIZED");
    http.assertError(renamed, 401, "UNAUTHORIZED");
    http.assertError(deleted, 401, "UNAUTHORIZED");
  }

  @Test
  @DisplayName("必须先改密码时，列表、新增、改名、删除都是 403、ACC_PASSWORD_CHANGE_REQUIRED（TAG-I02）")
  void mustChangePasswordBlocksTags() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix(), true);
    UUID tagId = UUID.randomUUID();

    HttpResponse<String> listed = http.get(tagsPath(account.ledgerId()), account.token());
    HttpResponse<String> created =
        http.postJson(tagsPath(account.ledgerId()), account.token(), Map.of("name", "可报销"));
    HttpResponse<String> renamed =
        http.putJson(tagPath(account.ledgerId(), tagId), account.token(), Map.of("name", "报销中"));
    HttpResponse<String> deleted =
        http.delete(tagPath(account.ledgerId(), tagId), account.token(), Map.of());

    http.assertError(listed, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    http.assertError(created, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    http.assertError(renamed, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
    http.assertError(deleted, 403, "ACC_PASSWORD_CHANGE_REQUIRED");
  }

  // ---------------------------------------------------------------- TAG-I03：别人的账本

  @Test
  @DisplayName("别人的账本：四个方法都是 403，正文里没有任何标签的字段，账本里的标签没有变（TAG-I03）")
  void othersLedgerTagsAreForbiddenWithoutData() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("tag" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("tag" + suffix());
    TagResponse expense = createTag(li, "报销");

    HttpResponse<String> listed = http.get(tagsPath(li.ledgerId()), zhang.token());
    HttpResponse<String> created =
        http.postJson(tagsPath(li.ledgerId()), zhang.token(), Map.of("name", "可报销"));
    HttpResponse<String> renamed =
        http.putJson(tagPath(li.ledgerId(), expense.id()), zhang.token(), Map.of("name", "报销中"));
    HttpResponse<String> deleted =
        http.delete(tagPath(li.ledgerId(), expense.id()), zhang.token(), Map.of());

    ErrorResponse body = http.assertError(listed, 403, "FORBIDDEN");
    assertThat(body.message()).isEqualTo("没有权限做这个操作");
    http.assertError(created, 403, "FORBIDDEN");
    http.assertError(renamed, 403, "FORBIDDEN");
    http.assertError(deleted, 403, "FORBIDDEN");
    // 正文里没有任何标签的字段：只有错误的四个键
    assertThat(http.bodyKeys(listed))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(http.bodyKeys(created))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(http.bodyKeys(renamed))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    assertThat(http.bodyKeys(deleted))
        .containsExactlyInAnyOrder("code", "message", "details", "requestId");
    // li 的账本里没有多出来的标签，报销没有变
    TagListResponse liTags = listTags(li);
    assertThat(liTags.items()).hasSize(1);
    assertThat(liTags.items().getFirst().id()).isEqualTo(expense.id());
    assertThat(liTags.items().getFirst().name()).isEqualTo("报销");
  }

  // ---------------------------------------------------------------- TAG-I04、I05、I07：新增

  @Test
  @DisplayName("新增两个标签再列表：都是 201，正文含四个字段；列表按名称的拼音序排（TAG-I04）")
  void createTagsAndListSortedByName() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());

    HttpResponse<String> first =
        http.postJson(tagsPath(account.ledgerId()), account.token(), Map.of("name", "可报销"));
    HttpResponse<String> second =
        http.postJson(tagsPath(account.ledgerId()), account.token(), Map.of("name", "出差"));

    assertThat(first.statusCode()).isEqualTo(201);
    TagResponse firstBody = http.read(first, TagResponse.class);
    assertThat(firstBody.id()).isNotNull();
    assertThat(firstBody.name()).isEqualTo("可报销");
    assertThat(firstBody.createdAt()).isNotNull();
    assertThat(firstBody.updatedAt()).isNotNull();
    assertThat(second.statusCode()).isEqualTo(201);
    TagResponse secondBody = http.read(second, TagResponse.class);
    assertThat(secondBody.id()).isNotNull();
    assertThat(secondBody.name()).isEqualTo("出差");
    assertThat(secondBody.createdAt()).isNotNull();
    assertThat(secondBody.updatedAt()).isNotNull();

    TagListResponse list = listTags(account);
    // 按拼音序排：出（chū）在可（kě）之前（这个样本两种排法的次序一样）
    assertThat(list.items()).extracting(TagResponse::name).containsExactly("出差", "可报销");
  }

  // ---------------------------------------------------------------- F3-U01：列表按拼音序

  @Test
  @DisplayName("三个标签 香蕉、苹果、菠菜：列表依次是 菠菜、苹果、香蕉（拼音序；码点序是 苹果、菠菜、香蕉）（F3-U01）")
  void tagsAreListedInPinyinOrder() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());

    createTag(account, "香蕉");
    createTag(account, "苹果");
    createTag(account, "菠菜");

    TagListResponse list = listTags(account);
    assertThat(list.items()).extracting(TagResponse::name).containsExactly("菠菜", "苹果", "香蕉");
  }

  @Test
  @DisplayName("重名（原名和带首尾空白的）：都是 422 TAG_NAME_DUPLICATE，没有多出来的标签（TAG-I05）")
  void duplicateNameIncludingWhitespaceVariantIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());
    createTag(account, "可报销");

    HttpResponse<String> exact =
        http.postJson(tagsPath(account.ledgerId()), account.token(), Map.of("name", "可报销"));
    HttpResponse<String> padded =
        http.postJson(tagsPath(account.ledgerId()), account.token(), Map.of("name", " 可报销 "));

    http.assertError(exact, 422, "TAG_NAME_DUPLICATE");
    http.assertError(padded, 422, "TAG_NAME_DUPLICATE");
    assertThat(listTags(account).items()).hasSize(1);
  }

  @Test
  @DisplayName("新建带首尾空白的名称：201，存的是去掉空白之后的名称（TAG-I07）")
  void createTrimsName() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());

    HttpResponse<String> response =
        http.postJson(tagsPath(account.ledgerId()), account.token(), Map.of("name", "  可退税 "));

    assertThat(response.statusCode()).isEqualTo(201);
    TagResponse body = http.read(response, TagResponse.class);
    assertThat(body.name()).isEqualTo("可退税");
  }

  // ---------------------------------------------------------------- TAG-I08 到 I10：改名

  @Test
  @DisplayName("改名：200，名称更新；列表里只有改后的（TAG-I08）")
  void renameUpdatesNameAndList() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());
    TagResponse expense = createTag(account, "可报销");

    HttpResponse<String> response =
        http.putJson(
            tagPath(account.ledgerId(), expense.id()), account.token(), Map.of("name", "报销中"));

    assertThat(response.statusCode()).isEqualTo(200);
    TagResponse body = http.read(response, TagResponse.class);
    assertThat(body.id()).isEqualTo(expense.id());
    assertThat(body.name()).isEqualTo("报销中");
    assertThat(listTags(account).items()).extracting(TagResponse::name).containsExactly("报销中");
  }

  @Test
  @DisplayName("改成另一个标签的名称：422 TAG_NAME_DUPLICATE，名称不变（TAG-I09）")
  void renameIntoAnotherTagsNameIsRejected() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());
    TagResponse expense = createTag(account, "可报销");
    createTag(account, "出差");

    HttpResponse<String> response =
        http.putJson(
            tagPath(account.ledgerId(), expense.id()), account.token(), Map.of("name", "出差"));

    http.assertError(response, 422, "TAG_NAME_DUPLICATE");
    assertThat(listTags(account).items())
        .extracting(TagResponse::name)
        .containsExactly("出差", "可报销");
  }

  @Test
  @DisplayName("改成自己现在的名称：200，不算重名（TAG-I10）")
  void renameToOwnNameIsAllowed() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());
    TagResponse expense = createTag(account, "可报销");

    HttpResponse<String> response =
        http.putJson(
            tagPath(account.ledgerId(), expense.id()), account.token(), Map.of("name", "可报销"));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(listTags(account).items()).extracting(TagResponse::name).containsExactly("可报销");
  }

  // ---------------------------------------------------------------- TAG-I11：删除不影响流水

  @Test
  @DisplayName("删除标签：204，列表变空；流水的条数、内容都不变（TAG-I11）")
  void deleteTagDoesNotTouchTransactions() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());
    TagResponse expense = createTag(account, "可报销");
    Account cash =
        testAccounts.createAccount(
            account.ledgerId(),
            account.userId(),
            "现金",
            AccountType.CASH,
            null,
            "100",
            OPENING_DEC_1);
    UUID dining = presetId(account.ledgerId(), "餐饮");
    testAccounts.recordExpense(
        account.ledgerId(), account.userId(), cash.getId(), dining, "12.50", DEC_20);
    testAccounts.recordExpense(
        account.ledgerId(), account.userId(), cash.getId(), dining, "8.00", DEC_20);
    TransactionListResponse before = listTransactions(account);

    HttpResponse<String> response =
        http.delete(tagPath(account.ledgerId(), expense.id()), account.token(), Map.of());

    assertThat(response.statusCode()).isEqualTo(204);
    assertThat(listTags(account).items()).isEmpty();
    TransactionListResponse after = listTransactions(account);
    assertThat(after.total()).isEqualTo(before.total()).isEqualTo(2);
    // 内容逐项相等（金额、类型、备注都在里面），两个合计也相等（删除标签不动流水）
    assertThat(after.items()).isEqualTo(before.items());
    assertThat(after.incomeTotal()).isEqualByComparingTo(before.incomeTotal());
    assertThat(after.expenseTotal()).isEqualByComparingTo(before.expenseTotal());
  }

  // ---------------------------------------------------------------- TAG-I12：上限 50 个

  @Test
  @DisplayName("连续建 50 个标签都是 201；第 51 个是 422 TAG_LIMIT_EXCEEDED（TAG-I12）")
  void fiftyFirstTagIsLimitExceeded() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());

    for (int i = 1; i <= TAG_LIMIT; i++) {
      HttpResponse<String> response =
          http.postJson(
              tagsPath(account.ledgerId()),
              account.token(),
              Map.of("name", String.format("标签%02d", i)));
      assertThat(response.statusCode()).as("第 %d 个标签，响应正文：%s", i, response.body()).isEqualTo(201);
    }

    HttpResponse<String> fiftyFirst =
        http.postJson(tagsPath(account.ledgerId()), account.token(), Map.of("name", "标签51"));

    http.assertError(fiftyFirst, 422, "TAG_LIMIT_EXCEEDED");
    assertThat(listTags(account).items()).hasSize(TAG_LIMIT);
  }

  // ---------------------------------------------------------------- TAG-I13、I14：不在路径里的账本或不存在

  @Test
  @DisplayName("别人的账本的标签，用自己的账本标识发改名和删除：都是 404，别人的标签没有变（TAG-I13）")
  void tagFromOthersLedgerIsNotFoundOnOwnLedger() throws Exception {
    TestAccounts.TestAccount zhang = testAccounts.create("tag" + suffix());
    TestAccounts.TestAccount li = testAccounts.create("tag" + suffix());
    TagResponse expense = createTag(li, "报销");

    HttpResponse<String> renamed =
        http.putJson(tagPath(zhang.ledgerId(), expense.id()), zhang.token(), Map.of("name", "报销中"));
    HttpResponse<String> deleted =
        http.delete(tagPath(zhang.ledgerId(), expense.id()), zhang.token(), Map.of());

    http.assertError(renamed, 404, "NOT_FOUND");
    http.assertError(deleted, 404, "NOT_FOUND");
    // li 的账本里报销没有变
    TagListResponse liTags = listTags(li);
    assertThat(liTags.items()).hasSize(1);
    assertThat(liTags.items().getFirst().name()).isEqualTo("报销");
  }

  @Test
  @DisplayName("随机的标识：改名和删除都是 404（TAG-I14）")
  void randomTagIdIsNotFound() throws Exception {
    TestAccounts.TestAccount account = testAccounts.create("tag" + suffix());

    HttpResponse<String> renamed =
        http.putJson(
            tagPath(account.ledgerId(), UUID.randomUUID()), account.token(), Map.of("name", "可报销"));
    HttpResponse<String> deleted =
        http.delete(tagPath(account.ledgerId(), UUID.randomUUID()), account.token(), Map.of());

    http.assertError(renamed, 404, "NOT_FOUND");
    http.assertError(deleted, 404, "NOT_FOUND");
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 走接口新建一个标签并断言是 201，返回响应。 */
  private TagResponse createTag(TestAccounts.TestAccount owner, String name) throws Exception {
    HttpResponse<String> response =
        http.postJson(tagsPath(owner.ledgerId()), owner.token(), Map.of("name", name));
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(201);
    return http.read(response, TagResponse.class);
  }

  /** 读自己的标签列表并断言是 200。 */
  private TagListResponse listTags(TestAccounts.TestAccount owner) throws Exception {
    HttpResponse<String> response = http.get(tagsPath(owner.ledgerId()), owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, TagListResponse.class);
  }

  /** 读流水列表的第一页并断言是 200。 */
  private TransactionListResponse listTransactions(TestAccounts.TestAccount owner)
      throws Exception {
    HttpResponse<String> response =
        http.get("/api/v1/ledgers/" + owner.ledgerId() + "/transactions", owner.token());
    assertThat(response.statusCode()).isEqualTo(200);
    return http.read(response, TransactionListResponse.class);
  }

  /** 账本里第一个指定名称的预置分类（餐饮在预置里）。 */
  private UUID presetId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  private String tagsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/tags";
  }

  private String tagPath(UUID ledgerId, UUID tagId) {
    return tagsPath(ledgerId) + "/" + tagId;
  }
}
