package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.application.LedgerDataPurgeService;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Tag;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TagRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestFamilies;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 按账本清数据的应用服务（F-004 设计 1.5、3.3 节；决策 06）：解散家庭时由 family 的应用服务在同一个事务里调。 用例是 FAM-D16 和 TXM-I21，见
 * test-cases/家庭.md 和 test-cases/交易与成员.md。
 *
 * <p>清数据的四条批量删除绕过持久化上下文，核对结果直接对着数据库查（JDBC），不从仓储读聚合（照 {@code TransactionsBulkUpdateTest} 的做法）。
 * 用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class LedgerDataPurgeIntegrationTest extends AbstractIntegrationTest {

  @Autowired private LedgerDataPurgeService purgeService;

  @Autowired private TestAccounts testAccounts;

  @Autowired private TestFamilies testFamilies;

  @Autowired private AccountRepository accountRepository;

  @Autowired private CategoryRepository categoryRepository;

  @Autowired private TagRepository tagRepository;

  @Autowired private TransactionRepository transactionRepository;

  @Autowired private UuidV7Generator idGenerator;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName(
      "purge 把一个账本的四类数据删干净（含已删除的交易），别的账本不动；memberProfileInUse 对已删除未清除的引用也为真（FAM-D16、TXM-I21）")
  void purgeRemovesAllDataOfOneLedgerAndKeepsOthers() {
    // TXM-I21、FAM-D16（设计 1.5、3.3 节；决策 06）：P 是 F1 的家庭账本——账户 2 个、交易 3 笔（1 笔已删除还没清除，
    // 引用档案 甲 的就是它）、分类 54 个（53 个预置 + 1 个自定义，挂在预置分类下面：分类表有指向本表的自引用外键，
    // 同一条删除语句里父子一起删，PostgreSQL 在语句结束时核对，不拦）；标签 1 个。Pz 是 zhang 的个人账本，各有若干。
    // 删除的次序（交易 → 账户 → 分类 → 标签，设计 3.3 节）由外键约束兜着：次序不对 purge 会撞外键失败
    TestAccounts.TestAccount zhang = testAccounts.create("purge" + randomSuffix());
    UUID personalLedger = zhang.ledgerId();
    UUID family = testFamilies.createFamily(zhang.userId(), "张家");
    UUID familyLedger = testFamilies.createFamilyLedger(family, "张家", zhang.userId());
    UUID profileJia = testFamilies.addMemberProfile(family, null, "甲");
    UUID profileYi = testFamilies.addMemberProfile(family, null, "乙");

    // P 的账户 2 个、分类 54 个（53 预置 + 1 个自定义）、标签 1 个
    Account cash =
        testAccounts.createAccount(
            familyLedger,
            zhang.userId(),
            "现金",
            AccountType.CASH,
            null,
            "0",
            LocalDate.of(2026, 12, 1));
    Account card =
        testAccounts.createAccount(
            familyLedger,
            zhang.userId(),
            "储蓄卡",
            AccountType.DEBIT_CARD,
            null,
            "0",
            LocalDate.of(2026, 12, 1));
    UUID presetFood = expenseCategoryId(familyLedger, "餐饮");
    Category custom =
        Category.create(
            idGenerator.next(),
            familyLedger,
            CategoryType.EXPENSE,
            "自定义",
            Optional.of(presetFood),
            Optional.empty(),
            false,
            false,
            zhang.userId(),
            1,
            Instant.now(clock));
    categoryRepository.save(custom);
    tagRepository.save(
        Tag.create(idGenerator.next(), familyLedger, "要报销", zhang.userId(), Instant.now(clock)));

    // Pz 的：账户 1 个、交易 1 笔、分类 53 个（建账本时复制好的预置）、标签 1 个
    Account personalAccount =
        testAccounts.createAccount(
            personalLedger,
            zhang.userId(),
            "个人现金",
            AccountType.CASH,
            null,
            "0",
            LocalDate.of(2026, 12, 1));
    UUID personalFood = expenseCategoryId(personalLedger, "餐饮");
    testAccounts.recordExpense(
        personalLedger,
        zhang.userId(),
        personalAccount.getId(),
        personalFood,
        "8.00",
        LocalDate.of(2026, 12, 26));
    tagRepository.save(
        Tag.create(idGenerator.next(), personalLedger, "个人标签", zhang.userId(), Instant.now(clock)));

    // P 的交易 3 笔：两笔正常、一笔引用档案 甲 的已删除还没清除（直接经真实的仓储保存，FAM-U26 的工厂带成员档案）
    testAccounts.recordExpense(
        familyLedger,
        zhang.userId(),
        cash.getId(),
        presetFood,
        "12.50",
        LocalDate.of(2026, 12, 26));
    testAccounts.recordExpense(
        familyLedger,
        zhang.userId(),
        card.getId(),
        custom.getId(),
        "6.00",
        LocalDate.of(2026, 12, 26));
    Transaction deleted =
        transactionRepository.save(
            Transaction.record(
                idGenerator.next(),
                familyLedger,
                TransactionType.EXPENSE,
                Money.of("99.00", "CNY"),
                BigDecimal.ONE,
                ExchangeRateSource.AUTO,
                null,
                null,
                2,
                LocalDate.of(2026, 12, 26),
                cash.getId(),
                presetFood,
                false,
                profileJia,
                null,
                null,
                Instant.now(clock)));
    deleted.delete(Instant.now(clock), zhang.userId());
    transactionRepository.save(deleted);

    // 前置核对：P 的四类数据和用例表一致
    assertThat(countOf("transactions", familyLedger)).isEqualTo(3);
    assertThat(countOf("accounts", familyLedger)).isEqualTo(2);
    assertThat(countOf("categories", familyLedger)).isEqualTo(54);
    assertThat(countOf("tags", familyLedger)).isEqualTo(1);
    assertThat(purgeService.memberProfileInUse(profileJia)).as("已删除未清除的引用也算名下有交易（GR-19）").isTrue();
    assertThat(purgeService.memberProfileInUse(profileYi)).as("没有任何交易引用是假").isFalse();

    int deletedTransactions = purgeService.purge(familyLedger);

    assertThat(deletedTransactions).as("返回删除的交易数（含已删除的那笔）").isEqualTo(3);
    assertThat(countOf("transactions", familyLedger)).as("P 的交易没有了（含已删除的）").isZero();
    assertThat(countOf("accounts", familyLedger)).as("P 的账户没有了").isZero();
    assertThat(countOf("categories", familyLedger)).as("P 的分类没有了（含父子一起删的自定义分类）").isZero();
    assertThat(countOf("tags", familyLedger)).as("P 的标签没有了").isZero();
    assertThat(countOf("transactions", personalLedger)).as("Pz 的交易都在").isEqualTo(1);
    assertThat(countOf("accounts", personalLedger)).as("Pz 的账户都在").isEqualTo(1);
    assertThat(countOf("categories", personalLedger)).as("Pz 的分类都在").isEqualTo(53);
    assertThat(countOf("tags", personalLedger)).as("Pz 的标签都在").isEqualTo(1);
    assertThat(purgeService.memberProfileInUse(profileJia)).as("清完之后档案名下没有交易了").isFalse();
  }

  @Test
  @DisplayName("解散清账时转账行和指向它的损益行同批同在也清得干净、不报外键违规，别的账本不动（TRF-D04）")
  void purgeRemovesTransferAndItsFxRowTogether() {
    // TRF-D04（需求 34；决策 06；设计 1.4.5 节）：家庭账本 P 有一笔转账行、一条指向它的损益行（两行同批同在）、
    // 账户和普通交易若干；purge 之后 P 的交易（转账行和损益行一起）、账户、分类、标签都清干净；
    // deleteAllByLedgerId 的同一条语句里父子都删，自引用外键在语句结束时核对（照 parent_id 的既有口径）
    TestAccounts.TestAccount owner = testAccounts.create("purgf" + randomSuffix());
    UUID personalLedger = owner.ledgerId();
    UUID family = testFamilies.createFamily(owner.userId(), "李家");
    UUID familyLedger = testFamilies.createFamilyLedger(family, "李家", owner.userId());

    Account cash =
        testAccounts.createAccount(
            familyLedger,
            owner.userId(),
            "现金",
            AccountType.CASH,
            null,
            "0",
            LocalDate.of(2026, 12, 1));
    Account savings =
        testAccounts.createAccount(
            familyLedger,
            owner.userId(),
            "储蓄卡",
            AccountType.DEBIT_CARD,
            null,
            "0",
            LocalDate.of(2026, 12, 1));
    UUID food = expenseCategoryId(familyLedger, "餐饮");
    // P 的交易 3 笔：一笔转账（两腿五列齐全）、指向它的损益行（收入 0.01、挂转入账户名下）、一笔普通支出
    Transaction transfer =
        testAccounts.transfer(
            familyLedger,
            owner.userId(),
            cash.getId(),
            savings.getId(),
            "20",
            LocalDate.of(2026, 12, 26));
    Transaction fxRow =
        Transaction.recordExchangeGainLoss(
            idGenerator.next(),
            familyLedger,
            TransactionType.INCOME,
            Money.of("0.01", "CNY"),
            LocalDate.of(2026, 12, 26),
            2,
            food,
            savings.getId(),
            transfer.getId(),
            null,
            Instant.now(clock));
    transactionRepository.save(fxRow);
    testAccounts.recordExpense(
        familyLedger, owner.userId(), cash.getId(), food, "8.00", LocalDate.of(2026, 12, 26));
    // Pz 的个人账本各有一笔，证明 purge 不动它
    Account personalAccount =
        testAccounts.createAccount(
            personalLedger,
            owner.userId(),
            "个人现金",
            AccountType.CASH,
            null,
            "0",
            LocalDate.of(2026, 12, 1));
    UUID personalFood = expenseCategoryId(personalLedger, "餐饮");
    testAccounts.recordExpense(
        personalLedger,
        owner.userId(),
        personalAccount.getId(),
        personalFood,
        "6.00",
        LocalDate.of(2026, 12, 26));

    assertThat(countOf("transactions", familyLedger)).as("前置：P 有三笔交易").isEqualTo(3);

    int deletedTransactions = purgeService.purge(familyLedger);

    assertThat(deletedTransactions).as("返回删除的交易数（转账、损益、支出）").isEqualTo(3);
    assertThat(countOf("transactions", familyLedger)).as("P 的交易清干净（转账行和损益行同批同在，不报外键违规）").isZero();
    assertThat(countOf("accounts", familyLedger)).as("P 的账户没有了").isZero();
    assertThat(countOf("categories", familyLedger)).as("P 的分类没有了").isZero();
    assertThat(countOf("transactions", personalLedger)).as("Pz 的交易都在").isEqualTo(1);
    assertThat(countOf("accounts", personalLedger)).as("Pz 的账户都在").isEqualTo(1);
  }

  /** 一张业务表里属于这个账本的行数（清数据的核对不经过仓储读聚合，直接对着数据库查）。 */
  private int countOf(String table, UUID ledgerId) {
    Integer count =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM " + table + " WHERE ledger_id = ?::uuid",
            Integer.class,
            ledgerId.toString());
    return count == null ? 0 : count;
  }

  /** 预置分类里按名称取一个支出分类的标识（账本建好时 53 个预置分类已经复制好）。 */
  private UUID expenseCategoryId(UUID ledgerId, String name) {
    return categoryRepository.findAllByLedgerId(ledgerId).stream()
        .filter(category -> category.getName().equals(name))
        .findFirst()
        .orElseThrow()
        .getId();
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
