package io.github.cwowhappy.familyfinance.family;

import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.json;
import static io.github.cwowhappy.familyfinance.support.IntegrationHttp.suffix;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.shared.api.ErrorResponse;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationHttp;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 家庭账本里的交易带成员档案（FS-TXN-01、03、06 在家庭账本里的部分；设计 1.5、2.4 节）： 记账、转账、编辑的成员规则，记账默认值的 {@code
 * memberProfileId}，列表、详情的成员字段，按成员的筛选（含已归档的档案和已删除的流水）， 成员能改别人的流水，退出之后留下的流水。 用例是 TXM-I01 到 TXM-I20，见
 * test-cases/交易与成员.md 第 1.1、1.2 节。
 *
 * <p>场景照用例的说明：家庭 F1（张家），{@code zhang} 是管理员、{@code li} 是成员， P 是家庭账本，Pz、Pl 是两个人的个人账本； 档案 张三 绑定 {@code
 * zhang}、李四 绑定 {@code li}、小张 没有绑定、老张（需要时归档）；P 里有 {@code zhang} 建的现金账户。 F-002、F-003 在个人账本下的用例不在这里重复
 * （个人账本的成员是空）。
 *
 * <p>响应按 {@code Map} 逐字段断言（写法照 {@code MemberProfileEndpointsIntegrationTest}）。造数经 {@link
 * TestFamilies} 和 {@link TestAccounts}，记账本身走接口（和真实请求同一条链路，幂等键的行用完清掉）。 和日期有关的用例把“今天”拨到
 * 2026-12-27（{@code TestClock} 先拨再造账号）； 造数之间用 {@code TestClock.advance} 把记账时间分开。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class TransactionMemberProfileIntegrationTest extends AbstractIntegrationTest {

  /** 日期相关的用例把“今天”拨到的时刻：UTC 2026-12-26 18 点，账本时区的今天是 2026-12-27（GR-26）。 */
  private static final Instant DECEMBER_26_EVENING = Instant.parse("2026-12-26T18:00:00Z");

  /** 账户造数用的期初日期：在拨动的“今天”之前。 */
  private static final LocalDate OPENING_DEC_1 = LocalDate.of(2026, 12, 1);

  /** 用例里交易的日期：在期初日期之后、“今天”（2026-12-27）之前。 */
  private static final LocalDate DEC_26 = LocalDate.of(2026, 12, 26);

  @Value("${local.server.port}")
  private int port;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private ObjectMapper objectMapper;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private MemberProfileRepository memberProfileRepository;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  private IntegrationHttp http;

  @BeforeEach
  void setUpHttp() {
    http = IntegrationHttp.create(port, objectMapper);
  }

  @AfterEach
  void resetClockAndCleanUp() {
    // 记一笔的幂等键的行落在共享的测试库里，用完清掉自己的行（照 TransactionEndpointsIntegrationTest 的做法；
    // 这个类造账号用了三个前缀：zhang 是 txmz、li 是 tml、别的家庭是 tmo）
    jdbcTemplate.update(
        "DELETE FROM idempotency_keys WHERE user_id IN (SELECT id FROM users WHERE username LIKE 'txm%'"
            + " OR username LIKE 'tml%' OR username LIKE 'tmo%')");
    TestClock.reset();
  }

  // ---------------------------------------------------------------- 1.1 记一笔、转账、编辑

  @Test
  @DisplayName("li 记一笔不带成员：201，成员是本人绑定的李四，库里也是（TXM-I01）")
  void recordWithoutMemberUsesActorBoundProfile() throws Exception {
    FamilyFixture f = fixture();

    Map<String, Object> body =
        readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "12.50", null));

    assertThat(body.get("memberProfileId")).as("成员是本人绑定的李四").isEqualTo(f.liSiId().toString());
    assertThat(body.get("memberProfileName")).isEqualTo("李四");
    assertThat(memberProfileIdInDb(body.get("id").toString()))
        .as("库里这一行的 member_profile_id 是李四")
        .isEqualTo(f.liSiId().toString());
  }

  @Test
  @DisplayName("li 记一笔带成员小张：201，成员是小张（TXM-I02）")
  void recordWithExplicitMemberUsesIt() throws Exception {
    FamilyFixture f = fixture();

    Map<String, Object> body =
        readMap(
            postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "12.50", f.xiaoZhangId()));

    assertThat(body.get("memberProfileId")).isEqualTo(f.xiaoZhangId().toString());
    assertThat(body.get("memberProfileName")).isEqualTo("小张");
  }

  @Test
  @DisplayName("成员档案是别的家庭的、已归档的、不存在的：都是 422 TXN_MEMBER_PROFILE_NOT_USABLE，没有记下（TXM-I03）")
  void recordWithUnusableMemberProfileIsRejected() throws Exception {
    FamilyFixture f = fixture();
    UUID laoLiId = otherFamilyProfileId();
    archiveProfile(f.laoZhangId());
    // 用例的表驱动：老李（别的家庭）、老张（本家庭、已归档）、不存在的标识
    List<UUID> unusable = List.of(laoLiId, f.laoZhangId(), UUID.randomUUID());

    for (UUID memberProfileId : unusable) {
      HttpResponse<String> response =
          postExpense(f.zhang(), f.familyLedgerId(), f.cash().getId(), "12.50", memberProfileId);

      http.assertError(response, 422, "TXN_MEMBER_PROFILE_NOT_USABLE");
    }
    assertThat(listTransactions(f.zhang(), f.familyLedgerId(), "").get("total"))
        .as("三次都没有记下交易")
        .isEqualTo(0);
  }

  @Test
  @DisplayName(
      "个人账本记一笔带成员是 422 VALIDATION_FAILED（memberProfileId/UNEXPECTED）；不带是 201、成员两个字段都是空（TXM-I04）")
  void personalLedgerRejectsMemberProfile() throws Exception {
    FamilyFixture f = fixture();
    Account salaryCard =
        testAccounts.createAccount(
            f.li().ledgerId(),
            f.li().userId(),
            "工资卡",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);

    HttpResponse<String> withMember =
        postExpense(f.li(), f.li().ledgerId(), salaryCard.getId(), "12.50", f.liSiId());
    ErrorResponse error = http.assertError(withMember, 422, "VALIDATION_FAILED");
    assertThat(error.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("memberProfileId", "UNEXPECTED"));

    Map<String, Object> body =
        readMap(postExpense(f.li(), f.li().ledgerId(), salaryCard.getId(), "12.50", null));
    assertThat(body.get("memberProfileId")).as("个人账本的流水成员是空").isNull();
    assertThat(body.get("memberProfileName")).isNull();
  }

  @Test
  @DisplayName("家庭账本的转账成员固定是本人绑定的李四；个人账本的转账成员是空（TXM-I05）")
  void transferMemberIsActorBoundProfileOrEmpty() throws Exception {
    FamilyFixture f = fixture();
    Account savings =
        testAccounts.createAccount(
            f.familyLedgerId(),
            f.zhang().userId(),
            "储蓄卡B",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);
    Account from =
        testAccounts.createAccount(
            f.li().ledgerId(),
            f.li().userId(),
            "现金A",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);
    Account to =
        testAccounts.createAccount(
            f.li().ledgerId(),
            f.li().userId(),
            "现金B",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);

    Map<String, Object> familyTransfer =
        readMap(
            postTransfer(
                f.li(), f.familyLedgerId(), f.cash().getId(), savings.getId(), "60", null));

    assertThat(familyTransfer.get("type")).isEqualTo("TRANSFER");
    assertThat(familyTransfer.get("memberProfileId"))
        .as("家庭账本的转账成员是李四")
        .isEqualTo(f.liSiId().toString());
    assertThat(familyTransfer.get("memberProfileName")).isEqualTo("李四");

    Map<String, Object> personalTransfer =
        readMap(postTransfer(f.li(), f.li().ledgerId(), from.getId(), to.getId(), "10", null));

    assertThat(personalTransfer.get("memberProfileId")).as("个人账本的转账成员是空").isNull();
    assertThat(personalTransfer.get("memberProfileName")).isNull();
  }

  @Test
  @DisplayName(
      "家庭账本的转账带 memberProfileId：422 VALIDATION_FAILED（memberProfileId/UNEXPECTED）（TXM-I06）")
  void transferWithMemberProfileIsUnexpected() throws Exception {
    FamilyFixture f = fixture();
    Account savings =
        testAccounts.createAccount(
            f.familyLedgerId(),
            f.zhang().userId(),
            "储蓄卡B",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);

    HttpResponse<String> response =
        postTransfer(
            f.li(), f.familyLedgerId(), f.cash().getId(), savings.getId(), "60", f.xiaoZhangId());

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("memberProfileId", "UNEXPECTED"));
  }

  @Test
  @DisplayName(
      "李四的绑定被清掉（数据异常）后，li 记支出和转账都是 422 VALIDATION_FAILED（memberProfileId/REQUIRED）（TXM-I07）")
  void missingBoundProfileIsRequired() throws Exception {
    FamilyFixture f = fixture();
    Account savings =
        testAccounts.createAccount(
            f.familyLedgerId(),
            f.zhang().userId(),
            "储蓄卡B",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);
    // 模拟数据异常：把李四的绑定清空（用例指定的办法）
    jdbcTemplate.update(
        "UPDATE member_profiles SET membership_id = NULL WHERE id = ?::uuid",
        f.liSiId().toString());

    HttpResponse<String> expense =
        postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "12.50", null);
    ErrorResponse expenseError = http.assertError(expense, 422, "VALIDATION_FAILED");
    assertThat(expenseError.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("memberProfileId", "REQUIRED"));

    HttpResponse<String> transfer =
        postTransfer(f.li(), f.familyLedgerId(), f.cash().getId(), savings.getId(), "60", null);
    ErrorResponse transferError = http.assertError(transfer, 422, "VALIDATION_FAILED");
    assertThat(transferError.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("memberProfileId", "REQUIRED"));
  }

  @Test
  @DisplayName("zhang 编辑 li 的流水把成员改成小张：200、姓名跟着变；不带 memberProfileId 的编辑是 422（REQUIRED）（TXM-I08）")
  void editChangesMemberAndRequiresIt() throws Exception {
    FamilyFixture f = fixture();
    UUID transport = presetCategoryId(f.familyLedgerId(), "交通");
    UUID transactionId =
        UUID.fromString(
            readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "12.50", null))
                .get("id")
                .toString());

    Map<String, Object> edited =
        readMap(
            putTransaction(
                f.zhang(),
                f.familyLedgerId(),
                transactionId,
                expenseBody(f.cash().getId(), transport, "20", DEC_26, f.xiaoZhangId())));

    assertThat(edited.get("memberProfileId")).isEqualTo(f.xiaoZhangId().toString());
    assertThat(edited.get("memberProfileName")).as("姓名跟着变").isEqualTo("小张");
    assertThat(new BigDecimal(edited.get("amount").toString())).isEqualByComparingTo("20");

    HttpResponse<String> withoutMember =
        putTransaction(
            f.zhang(),
            f.familyLedgerId(),
            transactionId,
            expenseBody(f.cash().getId(), transport, "25", DEC_26, null));
    ErrorResponse error = http.assertError(withoutMember, 422, "VALIDATION_FAILED");
    assertThat(error.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("memberProfileId", "REQUIRED"));
  }

  @Test
  @DisplayName("编辑时带的还是原来那份已归档的档案：放行；改成别的：422 TXN_MEMBER_PROFILE_NOT_USABLE（TXM-I09）")
  void archivedOriginalIsAllowedOnEdit() throws Exception {
    FamilyFixture f = fixture();
    UUID dining = presetCategoryId(f.familyLedgerId(), "餐饮");
    UUID transactionId =
        UUID.fromString(
            readMap(
                    postExpense(
                        f.li(), f.familyLedgerId(), f.cash().getId(), "12.50", f.xiaoZhangId()))
                .get("id")
                .toString());
    archiveProfile(f.xiaoZhangId());
    // 用例的场景里老张也是已归档的：改成它才是 TXN_MEMBER_PROFILE_NOT_USABLE（本家庭、非原来的档案）
    archiveProfile(f.laoZhangId());

    Map<String, Object> kept =
        readMap(
            putTransaction(
                f.zhang(),
                f.familyLedgerId(),
                transactionId,
                expenseBody(f.cash().getId(), dining, "20", DEC_26, f.xiaoZhangId())));

    assertThat(kept.get("memberProfileId"))
        .as("原来是它的、已归档的放行")
        .isEqualTo(f.xiaoZhangId().toString());

    HttpResponse<String> changed =
        putTransaction(
            f.zhang(),
            f.familyLedgerId(),
            transactionId,
            expenseBody(f.cash().getId(), dining, "20", DEC_26, f.laoZhangId()));

    http.assertError(changed, 422, "TXN_MEMBER_PROFILE_NOT_USABLE");
  }

  @Test
  @DisplayName("个人账本的编辑带 memberProfileId：422 VALIDATION_FAILED（UNEXPECTED）（TXM-I10）")
  void personalLedgerEditWithMemberIsUnexpected() throws Exception {
    FamilyFixture f = fixture();
    Account cash =
        testAccounts.createAccount(
            f.zhang().ledgerId(),
            f.zhang().userId(),
            "现金A",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);
    UUID transactionId =
        UUID.fromString(
            readMap(postExpense(f.zhang(), f.zhang().ledgerId(), cash.getId(), "12.50", null))
                .get("id")
                .toString());

    HttpResponse<String> response =
        putTransaction(
            f.zhang(),
            f.zhang().ledgerId(),
            transactionId,
            expenseBody(
                cash.getId(),
                presetCategoryId(f.zhang().ledgerId(), "餐饮"),
                "20",
                DEC_26,
                f.zhangSanId()));

    ErrorResponse body = http.assertError(response, 422, "VALIDATION_FAILED");
    assertThat(body.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("memberProfileId", "UNEXPECTED"));
  }

  @Test
  @DisplayName("li 能编辑、删除 zhang 记的流水（家庭账本里的流水任何成员都可以改、删）（TXM-I11）")
  void anyMemberCanEditAndDeleteOthersTransactions() throws Exception {
    FamilyFixture f = fixture();
    UUID dining = presetCategoryId(f.familyLedgerId(), "餐饮");
    UUID transactionId =
        UUID.fromString(
            readMap(postExpense(f.zhang(), f.familyLedgerId(), f.cash().getId(), "12.50", null))
                .get("id")
                .toString());

    Map<String, Object> edited =
        readMap(
            putTransaction(
                f.li(),
                f.familyLedgerId(),
                transactionId,
                expenseBody(f.cash().getId(), dining, "30", DEC_26, f.zhangSanId())));

    assertThat(new BigDecimal(edited.get("amount").toString())).isEqualByComparingTo("30");
    assertThat(edited.get("memberProfileId")).isEqualTo(f.zhangSanId().toString());

    HttpResponse<String> deleted =
        http.delete(txPath(f.familyLedgerId(), transactionId), f.li().token(), Map.of());

    assertThat(deleted.statusCode()).isEqualTo(204);
    assertThat(listTransactions(f.li(), f.familyLedgerId(), "").get("total")).isEqualTo(0);
  }

  @Test
  @DisplayName("家庭账本里编辑转账：成员取编辑人绑定的档案（设计 1.5 节）")
  void transferEditTakesEditorBoundProfile() throws Exception {
    // 控制者的裁决（Task 9 评审，2026-12-29）：转账的成员请求里带不了（新建和编辑都经 checkConditionalRequired
    // 拦下），设计 1.5 节“转账固定是本人绑定的档案”对编辑同样成立——取的是操作人（编辑人）绑定的档案。
    FamilyFixture f = fixture();
    Account savings =
        testAccounts.createAccount(
            f.familyLedgerId(),
            f.zhang().userId(),
            "储蓄卡B",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);
    UUID first =
        UUID.fromString(
            readMap(
                    postTransfer(
                        f.zhang(),
                        f.familyLedgerId(),
                        f.cash().getId(),
                        savings.getId(),
                        "60",
                        null))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    UUID second =
        UUID.fromString(
            readMap(
                    postTransfer(
                        f.zhang(),
                        f.familyLedgerId(),
                        f.cash().getId(),
                        savings.getId(),
                        "30",
                        null))
                .get("id")
                .toString());

    // li（绑定 李四）编辑 zhang 记的转账，只改备注：成员变成李四
    Map<String, Object> edited =
        readMap(
            putTransaction(
                f.li(),
                f.familyLedgerId(),
                first,
                transferBody(f.cash().getId(), savings.getId(), "60", DEC_26, "搬家", null)));

    assertThat(edited.get("type")).isEqualTo("TRANSFER");
    assertThat(edited.get("note")).isEqualTo("搬家");
    assertThat(edited.get("memberProfileId")).as("成员取编辑人绑定的李四").isEqualTo(f.liSiId().toString());
    assertThat(edited.get("memberProfileName")).isEqualTo("李四");
    assertThat(memberProfileIdInDb(first.toString())).isEqualTo(f.liSiId().toString());

    // 编辑人没有绑定的档案（模拟数据异常，照 TXM-I07 的办法清掉李四的绑定）：REQUIRED
    jdbcTemplate.update(
        "UPDATE member_profiles SET membership_id = NULL WHERE id = ?::uuid",
        f.liSiId().toString());
    HttpResponse<String> withoutBound =
        putTransaction(
            f.li(),
            f.familyLedgerId(),
            second,
            transferBody(f.cash().getId(), savings.getId(), "30", DEC_26, null, null));

    ErrorResponse error = http.assertError(withoutBound, 422, "VALIDATION_FAILED");
    assertThat(error.details())
        .extracting(ErrorDetail::field, ErrorDetail::code)
        .containsExactly(tuple("memberProfileId", "REQUIRED"));
    assertThat(memberProfileIdInDb(second.toString()))
        .as("被拒的编辑没有改到这一笔")
        .isEqualTo(f.zhangSanId().toString());
  }

  // ---------------------------------------------------------------- 1.2 默认值、列表、详情、查找

  @Test
  @DisplayName("默认值按记账人区分：li 在 P 的支出默认是自己的交通，memberProfileId 是李四；Pl 的 memberProfileId 是空（TXM-I12）")
  void defaultsDerivePerUserAndCarryBoundProfile() throws Exception {
    FamilyFixture f = fixture();
    UUID traffic = presetCategoryId(f.familyLedgerId(), "交通");
    Account salaryCard =
        testAccounts.createAccount(
            f.li().ledgerId(),
            f.li().userId(),
            "工资卡",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);
    // zhang 在 P 记过支出（现金、餐饮）——不能影响 li 的默认值
    postExpense(f.zhang(), f.familyLedgerId(), f.cash().getId(), "12.50", null);
    TestClock.advance(Duration.ofMillis(10));
    // li 在 P 记过支出（现金、交通）
    postRawTransaction(
        f.li(), f.familyLedgerId(), expenseBody(f.cash().getId(), traffic, "3", DEC_26, null));
    TestClock.advance(Duration.ofMillis(10));
    // li 在 Pl 记过支出（工资卡）
    postExpense(f.li(), f.li().ledgerId(), salaryCard.getId(), "5", null);

    Map<String, Object> familyDefaults =
        readMap(http.get(defaultsPath(f.familyLedgerId()), f.li().token()));
    Map<String, Object> personalDefaults =
        readMap(http.get(defaultsPath(f.li().ledgerId()), f.li().token()));

    assertThat(familyDefaults.get("memberProfileId"))
        .as("P 的默认成员是李四")
        .isEqualTo(f.liSiId().toString());
    @SuppressWarnings("unchecked")
    Map<String, Object> familyExpense = (Map<String, Object>) familyDefaults.get("expense");
    assertThat(familyExpense.get("categoryId"))
        .as("支出的默认分类是 li 自己记的交通，不是 zhang 的餐饮")
        .isEqualTo(traffic.toString());
    assertThat(personalDefaults.get("memberProfileId")).as("Pl 的默认成员是空").isNull();
    @SuppressWarnings("unchecked")
    Map<String, Object> personalExpense = (Map<String, Object>) personalDefaults.get("expense");
    assertThat(personalExpense.get("accountId")).isEqualTo(salaryCard.getId().toString());
  }

  @Test
  @DisplayName("zhang 记过成员张三、小张的两笔：默认值的 memberProfileId 还是本人绑定的张三（TXM-I13）")
  void defaultsMemberIsBoundProfileNotLastRecorded() throws Exception {
    FamilyFixture f = fixture();
    postExpense(f.zhang(), f.familyLedgerId(), f.cash().getId(), "12.50", f.zhangSanId());
    TestClock.advance(Duration.ofMillis(10));
    postExpense(f.zhang(), f.familyLedgerId(), f.cash().getId(), "8", f.xiaoZhangId());

    Map<String, Object> defaults =
        readMap(http.get(defaultsPath(f.familyLedgerId()), f.zhang().token()));

    assertThat(defaults.get("memberProfileId"))
        .as("是本人绑定的张三，不是上一笔的小张")
        .isEqualTo(f.zhangSanId().toString());
  }

  @Test
  @DisplayName("列表的每一项和详情都带 memberProfileId、memberProfileName（TXM-I14）")
  void listAndDetailCarryMemberProfileFields() throws Exception {
    FamilyFixture f = fixture();
    UUID byZhangSan =
        UUID.fromString(
            readMap(
                    postExpense(
                        f.zhang(), f.familyLedgerId(), f.cash().getId(), "1", f.zhangSanId()))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    UUID byLiSi =
        UUID.fromString(
            readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "2", null))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    UUID byXiaoZhang =
        UUID.fromString(
            readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "3", f.xiaoZhangId()))
                .get("id")
                .toString());

    Map<String, Object> list = listTransactions(f.li(), f.familyLedgerId(), "");
    assertThat(list.get("total")).isEqualTo(3);
    assertThat(memberFieldOf(itemsOf(list), byZhangSan, "memberProfileId"))
        .isEqualTo(f.zhangSanId().toString());
    assertThat(memberFieldOf(itemsOf(list), byZhangSan, "memberProfileName")).isEqualTo("张三");
    assertThat(memberFieldOf(itemsOf(list), byLiSi, "memberProfileId"))
        .isEqualTo(f.liSiId().toString());
    assertThat(memberFieldOf(itemsOf(list), byLiSi, "memberProfileName")).isEqualTo("李四");
    assertThat(memberFieldOf(itemsOf(list), byXiaoZhang, "memberProfileId"))
        .isEqualTo(f.xiaoZhangId().toString());
    assertThat(memberFieldOf(itemsOf(list), byXiaoZhang, "memberProfileName")).isEqualTo("小张");

    Map<String, Object> detail =
        readMap(http.get(txPath(f.familyLedgerId(), byXiaoZhang), f.li().token()));
    assertThat(detail.get("memberProfileId")).isEqualTo(f.xiaoZhangId().toString());
    assertThat(detail.get("memberProfileName")).isEqualTo("小张");
  }

  @Test
  @DisplayName("按成员筛选：一个成员只有他的、两个成员是两笔并集、不存在的成员 0 项合计 0.00（TXM-I15）")
  void filterByMemberProfiles() throws Exception {
    FamilyFixture f = fixture();
    UUID byZhangSan =
        UUID.fromString(
            readMap(
                    postExpense(
                        f.zhang(), f.familyLedgerId(), f.cash().getId(), "1", f.zhangSanId()))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    UUID byLiSi =
        UUID.fromString(
            readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "2", null))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    // 第三笔记在小张名下：不在任何一个筛选结果里
    readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "3", f.xiaoZhangId()));

    Map<String, Object> onlyZhangSan =
        listTransactions(f.li(), f.familyLedgerId(), "?memberProfileId=" + f.zhangSanId());
    Map<String, Object> twoMembers =
        listTransactions(
            f.li(),
            f.familyLedgerId(),
            "?memberProfileId=" + f.zhangSanId() + "&memberProfileId=" + f.liSiId());
    Map<String, Object> unknownMember =
        listTransactions(f.li(), f.familyLedgerId(), "?memberProfileId=" + UUID.randomUUID());

    assertThat(idsOf(onlyZhangSan)).containsExactly(byZhangSan);
    assertThat(idsOf(twoMembers))
        .as("两个成员之内是“或者”，两笔都在")
        .containsExactlyInAnyOrder(byZhangSan, byLiSi);
    assertThat(unknownMember.get("total")).as("不存在的成员筛不出任何一笔").isEqualTo(0);
    assertThat(idsOf(unknownMember)).isEmpty();
    // 合计是两位小数（决策 02）：照 TransactionSearchIntegrationTest 的口径断言字符串本身
    assertThat(unknownMember.get("incomeTotal").toString()).isEqualTo("0.00");
    assertThat(unknownMember.get("expenseTotal").toString()).isEqualTo("0.00");
  }

  @Test
  @DisplayName("老张名下的流水（记账时正常、之后归档）按成员筛得到（TXM-I16）")
  void filterIncludesArchivedProfileTransactions() throws Exception {
    FamilyFixture f = fixture();
    UUID transactionId =
        UUID.fromString(
            readMap(
                    postExpense(
                        f.zhang(), f.familyLedgerId(), f.cash().getId(), "12.50", f.laoZhangId()))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    // 别的成员的一笔：筛老张时不在结果里
    readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "8", null));
    archiveProfile(f.laoZhangId());

    Map<String, Object> filtered =
        listTransactions(f.zhang(), f.familyLedgerId(), "?memberProfileId=" + f.laoZhangId());

    assertThat(idsOf(filtered)).as("已归档的档案名下的流水还在结果里").containsExactly(transactionId);
  }

  @Test
  @DisplayName("已删除的流水不在按成员筛的结果里（TXM-I17）")
  void filterExcludesDeletedTransactions() throws Exception {
    FamilyFixture f = fixture();
    UUID kept =
        UUID.fromString(
            readMap(
                    postExpense(
                        f.zhang(), f.familyLedgerId(), f.cash().getId(), "12.50", f.zhangSanId()))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    UUID removed =
        UUID.fromString(
            readMap(
                    postExpense(
                        f.zhang(), f.familyLedgerId(), f.cash().getId(), "8", f.zhangSanId()))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    // 别的成员的一笔活流水：筛 张三 时不在结果里
    readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "5", null));
    assertThat(
            http.delete(txPath(f.familyLedgerId(), removed), f.zhang().token(), Map.of())
                .statusCode())
        .as("前置：第二笔已删除")
        .isEqualTo(204);

    Map<String, Object> withType =
        listTransactions(
            f.zhang(), f.familyLedgerId(), "?memberProfileId=" + f.zhangSanId() + "&type=EXPENSE");
    Map<String, Object> withoutType =
        listTransactions(f.zhang(), f.familyLedgerId(), "?memberProfileId=" + f.zhangSanId());

    assertThat(idsOf(withType)).as("只筛出没删除的那一笔").containsExactly(kept);
    assertThat(idsOf(withoutType)).as("已删除的不在结果里").containsExactly(kept);
  }

  @Test
  @DisplayName("个人账本的流水按成员筛：0 项（成员都是空）（TXM-I18）")
  void personalLedgerMemberFilterMatchesNothing() throws Exception {
    FamilyFixture f = fixture();
    Account salaryCard =
        testAccounts.createAccount(
            f.li().ledgerId(),
            f.li().userId(),
            "工资卡",
            AccountType.CASH,
            null,
            "500",
            OPENING_DEC_1);
    postExpense(f.li(), f.li().ledgerId(), salaryCard.getId(), "12.50", null);

    Map<String, Object> filtered =
        listTransactions(f.li(), f.li().ledgerId(), "?memberProfileId=" + f.liSiId());

    assertThat(filtered.get("total")).as("个人账本的流水成员都是空，筛不出").isEqualTo(0);
  }

  @Test
  @DisplayName("家庭账本的账户全体成员可见：li 能看到 zhang 建的现金（TXM-I19）")
  void familyLedgerAccountsAreVisibleToMembers() throws Exception {
    FamilyFixture f = fixture();

    HttpResponse<String> response =
        http.get("/api/v1/ledgers/" + f.familyLedgerId() + "/accounts", f.li().token());

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(readMap(response).toString()).as("有 zhang 建的现金").contains("现金");
  }

  @Test
  @DisplayName("li 退出后留下的流水还在、成员还是李四，zhang 能改（TXM-I20）")
  void transactionsRemainAfterMemberLeaves() throws Exception {
    FamilyFixture f = fixture();
    UUID dining = presetCategoryId(f.familyLedgerId(), "餐饮");
    UUID first =
        UUID.fromString(
            readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "12.50", null))
                .get("id")
                .toString());
    TestClock.advance(Duration.ofMillis(10));
    UUID second =
        UUID.fromString(
            readMap(postExpense(f.li(), f.familyLedgerId(), f.cash().getId(), "8", null))
                .get("id")
                .toString());
    assertThat(
            http.delete("/api/v1/families/current/memberships/me", f.li().token(), Map.of())
                .statusCode())
        .as("前置：li 退出家庭")
        .isEqualTo(204);

    Map<String, Object> filtered =
        listTransactions(f.zhang(), f.familyLedgerId(), "?memberProfileId=" + f.liSiId());

    assertThat(idsOf(filtered)).as("两笔都在").containsExactlyInAnyOrder(first, second);
    assertThat(memberFieldOf(itemsOf(filtered), first, "memberProfileName")).isEqualTo("李四");

    Map<String, Object> edited =
        readMap(
            putTransaction(
                f.zhang(),
                f.familyLedgerId(),
                second,
                expenseBody(f.cash().getId(), dining, "20", DEC_26, f.liSiId())));

    assertThat(edited.get("memberProfileId")).as("成员还是李四").isEqualTo(f.liSiId().toString());
    assertThat(new BigDecimal(edited.get("amount").toString())).isEqualByComparingTo("20");
  }

  // ---------------------------------------------------------------- 造数和请求的辅助

  /** 造好的家庭场景（张家 F1，test-cases/交易与成员.md 的说明）：家庭账本 P、两个账号、四份档案和 zhang 建的现金账户。 */
  private record FamilyFixture(
      TestAccounts.TestAccount zhang,
      TestAccounts.TestAccount li,
      UUID familyId,
      UUID familyLedgerId,
      UUID zhangSanId,
      UUID liSiId,
      UUID xiaoZhangId,
      UUID laoZhangId,
      Account cash) {}

  /** 造完整的家庭场景：张家（zhang 管理员、li 成员）、家庭账本 P、四份档案（张三、李四、小张、老张）和现金账户。 */
  private FamilyFixture fixture() {
    TestClock.set(DECEMBER_26_EVENING);
    TestAccounts.TestAccount zhang = testAccounts.create("txmz" + suffix());
    UUID familyId = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedgerId = testFamilies.createFamilyLedger(familyId, "张家", zhang.userId());
    TestAccounts.TestAccount li = testAccounts.create("tml" + suffix());
    UUID liMembershipId = testFamilies.addMember(familyId, li.userId());
    UUID zhangSanId =
        testFamilies.addMemberProfile(familyId, membershipIdOf(zhang.userId(), familyId), "张三");
    UUID liSiId = testFamilies.addMemberProfile(familyId, liMembershipId, "李四");
    UUID xiaoZhangId = testFamilies.addMemberProfile(familyId, null, "小张");
    UUID laoZhangId = testFamilies.addMemberProfile(familyId, null, "老张");
    Account cash =
        testAccounts.createAccount(
            familyLedgerId, zhang.userId(), "现金", AccountType.CASH, null, "1000", OPENING_DEC_1);
    return new FamilyFixture(
        zhang, li, familyId, familyLedgerId, zhangSanId, liSiId, xiaoZhangId, laoZhangId, cash);
  }

  /** 另一个家庭（李家 F2）里的一份档案（老李，没有绑定）：别的家庭的档案不能被本家庭的流水引用（TXM-I03）。 */
  private UUID otherFamilyProfileId() {
    TestAccounts.TestAccount zhao = testAccounts.create("tmo" + suffix());
    UUID otherFamilyId = testFamilies.createFamily(zhao.userId(), "李家");
    return testFamilies.addMemberProfile(otherFamilyId, null, "老李");
  }

  /** 一个用户在一个家庭里的成员关系标识（造绑定档案的前置）。 */
  private UUID membershipIdOf(UUID userId, UUID familyId) {
    return UUID.fromString(
        jdbcTemplate.queryForObject(
            "SELECT id FROM family_memberships WHERE user_id = ?::uuid AND family_id = ?::uuid"
                + " ORDER BY joined_at LIMIT 1",
            String.class,
            userId.toString(),
            familyId.toString()));
  }

  /** 把一份档案归档（FS-ACC-06，不经接口）：夹具造的档案读出来归档再存回去（照 MemberProfileEndpointsIntegrationTest 的做法）。 */
  private void archiveProfile(UUID profileId) {
    MemberProfile profile = memberProfileRepository.findById(profileId).orElseThrow();
    profile.archive(Instant.now(clock));
    memberProfileRepository.save(profile);
  }

  /** 账本里第一个指定名称的预置分类（餐饮、交通都在预置里）。 */
  private UUID presetCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 支出的请求体；memberProfileId 为空时不带这个键。 */
  private String expenseBody(
      UUID accountId, UUID categoryId, String amount, LocalDate date, UUID memberProfileId) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "EXPENSE");
    body.put("amount", amount);
    body.put("accountId", accountId.toString());
    body.put("categoryId", categoryId.toString());
    body.put("transactionDate", date.toString());
    if (memberProfileId != null) {
      body.put("memberProfileId", memberProfileId.toString());
    }
    return json(body);
  }

  /** 转账的请求体；note、memberProfileId 为空时不带对应的键。 */
  private String transferBody(
      UUID fromAccountId,
      UUID toAccountId,
      String amount,
      LocalDate date,
      String note,
      UUID memberProfileId) {
    LinkedHashMap<String, Object> body = new LinkedHashMap<>();
    body.put("type", "TRANSFER");
    body.put("amount", amount);
    body.put("fromAccountId", fromAccountId.toString());
    body.put("toAccountId", toAccountId.toString());
    body.put("transactionDate", date.toString());
    if (note != null) {
      body.put("note", note);
    }
    if (memberProfileId != null) {
      body.put("memberProfileId", memberProfileId.toString());
    }
    return json(body);
  }

  /** 记一笔支出（带幂等键的 JSON POST），分类用预置的餐饮。 */
  private HttpResponse<String> postExpense(
      TestAccounts.TestAccount owner,
      UUID ledgerId,
      UUID accountId,
      String amount,
      UUID memberProfileId)
      throws Exception {
    return postRawTransaction(
        owner,
        ledgerId,
        expenseBody(accountId, presetCategoryId(ledgerId, "餐饮"), amount, DEC_26, memberProfileId));
  }

  /** 记一笔转账（带幂等键的 JSON POST）。 */
  private HttpResponse<String> postTransfer(
      TestAccounts.TestAccount owner,
      UUID ledgerId,
      UUID fromAccountId,
      UUID toAccountId,
      String amount,
      UUID memberProfileId)
      throws Exception {
    return postRawTransaction(
        owner,
        ledgerId,
        transferBody(fromAccountId, toAccountId, amount, DEC_26, null, memberProfileId));
  }

  /** 记一笔（POST /ledgers/{ledgerId}/transactions），幂等键每个请求一个。 */
  private HttpResponse<String> postRawTransaction(
      TestAccounts.TestAccount owner, UUID ledgerId, String body) throws Exception {
    return http.postRaw(
        txPath(ledgerId),
        owner.token(),
        body,
        Map.of(HttpHeaders.CONTENT_TYPE, "application/json", "Idempotency-Key", idempotencyKey()));
  }

  /** 编辑一笔（PUT，整体替换）。 */
  private HttpResponse<String> putTransaction(
      TestAccounts.TestAccount owner, UUID ledgerId, UUID transactionId, String body)
      throws Exception {
    return http.putRaw(
        txPath(ledgerId, transactionId),
        owner.token(),
        body,
        Map.of(HttpHeaders.CONTENT_TYPE, "application/json"));
  }

  /** 读流水列表（默认第一页），断言是 200 后按 Map 返回。 */
  private Map<String, Object> listTransactions(
      TestAccounts.TestAccount owner, UUID ledgerId, String query) throws Exception {
    HttpResponse<String> response = http.get(txPath(ledgerId) + query, owner.token());
    assertThat(response.statusCode()).as("响应正文：%s", response.body()).isEqualTo(200);
    return readMap(response);
  }

  /** 记账的默认值的路径。 */
  private String defaultsPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transaction-defaults";
  }

  private String txPath(UUID ledgerId) {
    return "/api/v1/ledgers/" + ledgerId + "/transactions";
  }

  private String txPath(UUID ledgerId, UUID transactionId) {
    return txPath(ledgerId) + "/" + transactionId;
  }

  /** 每个请求自己的幂等键（UUID）。 */
  private static String idempotencyKey() {
    return UUID.randomUUID().toString();
  }

  /** 响应正文解析成 Map。 */
  private Map<String, Object> readMap(HttpResponse<String> response) throws IOException {
    return objectMapper.readValue(response.body(), new TypeReference<Map<String, Object>>() {});
  }

  /** 列表响应里的 items。 */
  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> itemsOf(Map<String, Object> listBody) {
    return (List<Map<String, Object>>) listBody.get("items");
  }

  /** 列表里指定 id 的那一项的成员字段（断言辅助）。 */
  private static Object memberFieldOf(List<Map<String, Object>> items, UUID id, String field) {
    return items.stream()
        .filter(item -> id.toString().equals(item.get("id").toString()))
        .findFirst()
        .orElseThrow()
        .get(field);
  }

  /** 列表响应里的全部交易标识（断言辅助）。 */
  private static List<UUID> idsOf(Map<String, Object> listBody) {
    List<UUID> ids = new ArrayList<>();
    for (Map<String, Object> item : itemsOf(listBody)) {
      ids.add(UUID.fromString(item.get("id").toString()));
    }
    return ids;
  }

  /** 交易行里的成员档案（查库断言辅助，照 PROF-I13 的写法）。 */
  private String memberProfileIdInDb(String transactionId) {
    return jdbcTemplate.queryForObject(
        "SELECT member_profile_id FROM transactions WHERE id = ?::uuid",
        String.class,
        transactionId);
  }
}
