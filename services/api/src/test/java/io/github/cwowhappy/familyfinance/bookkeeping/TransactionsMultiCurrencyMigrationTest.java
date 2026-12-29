package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 交易表多币种的八个新列和 V0018 的约束、回填。用例是 FX-D01 到 FX-D05、TRF-D01、TRF-D02， 见
 * features/F-005-multi-currency/test-cases/外币记账.md 第 2 章和 test-cases/跨币种转账.md 第 2 章。
 *
 * <p>约束直接用 JDBC 插行来验（照 {@code ExchangeRatesMigrationTest}、{@code TransactionsMigrationTest} 的做法，
 * 绕过领域层，约束本身就是最后一道；本任务还没有任何业务路径写 {@code settled_amount} 和损益行， 造损益行就直接插 {@code source =
 * 'FX_GAIN_LOSS'} 的行）。服务的上下文能启动，本身就说明实体和迁移对得上 （{@code ddl-auto: validate}）；列对照的部分在 {@code
 * SchemaMatchesDesignMigrationTest}。
 *
 * <p>FX-D01 的回填只能在“迁移之前就有行”的库上验：在同一个 Testcontainers 的库上建一个临时的 schema， 用 Flyway 的程序化接口先跑到
 * V0017、插老样子的行、再跑到最新 （仓库里分步跑迁移的先例由本测试立下）， 不碰 Spring 上下文用的 public schema。其余用例插在 public
 * schema，行都记着账本的标识， 用例结束后清掉——用例之间互不依赖。
 */
@IntegrationTest
class TransactionsMultiCurrencyMigrationTest extends AbstractIntegrationTest {

  /** 底子的时刻：直接插的行的 created_at、updated_at 都用它（不取当前时间，全局约束的“时间”一条）。 */
  private static final OffsetDateTime T0 =
      OffsetDateTime.of(2026, 6, 1, 0, 0, 0, 0, ZoneOffset.UTC);

  /** 底子的交易日期。 */
  private static final LocalDate DEC_20 = LocalDate.of(2026, 12, 20);

  @Autowired private JdbcTemplate jdbcTemplate;

  @Autowired private DataSource dataSource;

  /** 用例在 public schema 里造过的账本：{@code @AfterEach} 按它清行（用例之间互不依赖）。 */
  private final List<UUID> createdLedgers = new ArrayList<>();

  @AfterEach
  void cleanUpRowsCreatedByTests() {
    for (UUID ledgerId : createdLedgers) {
      // 转账行先删：损益行有 ON DELETE CASCADE 会跟着走，剩下的收支行再删；之后才是引用它们的账户、分类和账本
      jdbcTemplate.update(
          "DELETE FROM transactions WHERE ledger_id = ?::uuid", ledgerId.toString());
      jdbcTemplate.update("DELETE FROM accounts WHERE ledger_id = ?::uuid", ledgerId.toString());
      jdbcTemplate.update("DELETE FROM categories WHERE ledger_id = ?::uuid", ledgerId.toString());
      jdbcTemplate.update("DELETE FROM ledgers WHERE id = ?::uuid", ledgerId.toString());
    }
    createdLedgers.clear();
  }

  @Test
  @DisplayName("既有转账行回填成两腿、收支行的新列全空、来源默认 AUTO（FX-D01）")
  void backfillsTransferLegsOnExistingRows() {
    // FX-D01（决策 05；设计 3.1、3.3 节）：回填只能在“迁移之前就有行”的库上验——
    // 临时 schema（名字随机）先跑到 V0017，插老样子的转账行和支出行，再跑到最新
    String schema = "fx_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
    try {
      Flyway.configure()
          .dataSource(dataSource)
          .locations("classpath:db/migration")
          .schemas(schema)
          .defaultSchema(schema)
          .target("0017")
          .load()
          .migrate();
      UUID userId = UUID.randomUUID();
      UUID ledgerId = UUID.randomUUID();
      UUID accountA = UUID.randomUUID();
      UUID accountB = UUID.randomUUID();
      UUID categoryId = UUID.randomUUID();
      insertTempUser(schema, userId);
      insertTempLedger(schema, ledgerId, userId);
      insertTempAccount(schema, accountA, ledgerId);
      insertTempAccount(schema, accountB, ledgerId);
      insertTempCategory(schema, categoryId, ledgerId);
      UUID transferId = UUID.randomUUID();
      UUID expenseId = UUID.randomUUID();
      insertOldStyleRow(schema, transferId, ledgerId, "TRANSFER", accountA, accountB, null);
      insertOldStyleRow(schema, expenseId, ledgerId, "EXPENSE", accountA, null, categoryId);

      Flyway.configure()
          .dataSource(dataSource)
          .locations("classpath:db/migration")
          .schemas(schema)
          .defaultSchema(schema)
          .load()
          .migrate();

      // 转账行回填成两腿：to_currency_code = currency_code、to_amount = amount、
      // to_exchange_rate = exchange_rate、to_base_amount = base_amount、conversion_rate =
      // exchange_rate（迁移里的 UPDATE）
      Map<String, Object> transfer = queryRowById(schema, transferId);
      assertThat(String.valueOf(transfer.get("to_currency_code")))
          .isEqualTo(String.valueOf(transfer.get("currency_code")));
      assertThat((BigDecimal) transfer.get("to_amount"))
          .isEqualByComparingTo((BigDecimal) transfer.get("amount"));
      assertThat((BigDecimal) transfer.get("to_exchange_rate"))
          .isEqualByComparingTo((BigDecimal) transfer.get("exchange_rate"));
      assertThat((BigDecimal) transfer.get("to_base_amount"))
          .isEqualByComparingTo((BigDecimal) transfer.get("base_amount"));
      assertThat((BigDecimal) transfer.get("conversion_rate"))
          .isEqualByComparingTo((BigDecimal) transfer.get("exchange_rate"));
      assertThat(String.valueOf(transfer.get("exchange_rate_source"))).isEqualTo("AUTO");
      assertThat(transfer.get("settled_amount")).isNull();
      assertThat(transfer.get("related_transaction_id")).isNull();

      // 收支行：五个两腿的新列都是空，来源也是默认的 AUTO
      Map<String, Object> expense = queryRowById(schema, expenseId);
      assertThat(expense.get("to_currency_code")).isNull();
      assertThat(expense.get("to_amount")).isNull();
      assertThat(expense.get("to_exchange_rate")).isNull();
      assertThat(expense.get("to_base_amount")).isNull();
      assertThat(expense.get("conversion_rate")).isNull();
      assertThat(expense.get("settled_amount")).isNull();
      assertThat(expense.get("related_transaction_id")).isNull();
      assertThat(String.valueOf(expense.get("exchange_rate_source"))).isEqualTo("AUTO");
    } finally {
      // 临时 schema 用完就删（with CASCADE，里面的表都跟着走），不碰 Spring 上下文用的 public schema
      jdbcTemplate.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
    }
  }

  @Test
  @DisplayName("source 的十个合法取值都插得进去，字典外的取值违反 ck_transactions_source（FX-D02）")
  void allTenSourcesAreAcceptedAndUnknownOneIsRejected() {
    // FX-D02（决策 06；设计 3.2 节）：约束重建后的十个取值含 FX_GAIN_LOSS——
    // 损益行按 by_type 的扩展必须有 related_transaction_id，先插一笔转账行给它指向
    Scene scene = newScene();
    UUID transferId = UUID.randomUUID();
    insertTransferRow(scene, transferId);
    for (String source :
        List.of(
            "MANUAL",
            "RECURRING_BILL",
            "INVESTMENT_INCOME",
            "INSURANCE_PREMIUM",
            "LOAN_REGISTRATION",
            "BORROWING_REGISTRATION",
            "IMPORT",
            "CROSS_LEDGER",
            "LOAN_REPAYMENT_OFFSET")) {
      UUID id = UUID.randomUUID();
      insertTransactionRow(
          id,
          scene.ledgerId(),
          "EXPENSE",
          source,
          "AUTO",
          new BigDecimal("10"),
          BigDecimal.ONE,
          new BigDecimal("10.00"),
          null,
          scene.categoryId(),
          scene.accountA(),
          null,
          null,
          null,
          null,
          null,
          null,
          null);
    }
    UUID gainLossId = UUID.randomUUID();
    insertTransactionRow(
        gainLossId,
        scene.ledgerId(),
        "EXPENSE",
        "FX_GAIN_LOSS",
        "AUTO",
        new BigDecimal("0.50"),
        BigDecimal.ONE,
        new BigDecimal("0.50"),
        null,
        scene.categoryId(),
        scene.accountB(),
        null,
        null,
        null,
        null,
        null,
        null,
        transferId);

    assertThatThrownBy(() ->
            insertTransactionRow(
                UUID.randomUUID(),
                scene.ledgerId(),
                "EXPENSE",
                "EXCHANGE",
                "AUTO",
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                null,
                scene.categoryId(),
                scene.accountA(),
                null,
                null,
                null,
                null,
                null,
                null,
                null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_transactions_source");
    // 坏行一条都没进去：十一个合法的行（十笔收支加转账本体）都在
    Integer rowCount =
        jdbcTemplate.queryForObject(
            "SELECT count(*) FROM transactions WHERE ledger_id = ?::uuid",
            Integer.class,
            scene.ledgerId().toString());
    assertThat(rowCount).isEqualTo(11);
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rowsViolatingOneCheck")
  @DisplayName("金额与汇率来源的 CHECK：每行只违反一条的插行被对应的约束拒绝（FX-D03）")
  void amountsAndRateSourceChecksRejectInvalidRows(String description, BadRow row) {
    // FX-D03（设计 3.2 节）：settled_amount、to_amount、to_exchange_rate、conversion_rate 必须是正数或空，
    // exchange_rate_source 只认 AUTO、MANUAL
    Scene scene = newScene();
    DataIntegrityViolationException thrown =
        catchViolation(() ->
            insertTransactionRow(
                UUID.randomUUID(),
                scene.ledgerId(),
                row.type(),
                "MANUAL",
                row.exchangeRateSource(),
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                row.settledAmount(),
                row.categoryId() ? scene.categoryId() : null,
                scene.accountA(),
                row.toAccountId() ? scene.accountB() : null,
                row.toCurrencyCode(),
                row.toAmount(),
                row.toExchangeRate(),
                row.toBaseAmount(),
                row.conversionRate(),
                null));
    assertThat(thrown).as("这一行应当被拒绝：%s", description).isNotNull();
    assertThat(thrown.getMessage()).contains(row.expectedConstraint());
  }

  /** FX-D03 的行：底子是一笔合规的支出（金额 10、汇率 1、来源 MANUAL），只把要违反的那一列换成坏值。 */
  record BadRow(
      String description,
      String type,
      boolean categoryId,
      boolean toAccountId,
      String exchangeRateSource,
      BigDecimal settledAmount,
      String toCurrencyCode,
      BigDecimal toAmount,
      BigDecimal toExchangeRate,
      BigDecimal toBaseAmount,
      BigDecimal conversionRate,
      String expectedConstraint) {}

  static Stream<Arguments> rowsViolatingOneCheck() {
    return Stream.of(
        arguments(
            "实扣金额是 0",
            new BadRow(
                "实扣金额是 0",
                "EXPENSE",
                true,
                false,
                "AUTO",
                new BigDecimal("0"),
                null,
                null,
                null,
                null,
                null,
                "ck_transactions_amounts")),
        arguments(
            "转入金额是负数",
            new BadRow(
                "转入金额是负数",
                "TRANSFER",
                false,
                true,
                "AUTO",
                null,
                "CNY",
                new BigDecimal("-1"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                BigDecimal.ONE,
                "ck_transactions_amounts")),
        arguments(
            "转入腿的汇率是 0",
            new BadRow(
                "转入腿的汇率是 0",
                "TRANSFER",
                false,
                true,
                "AUTO",
                null,
                "CNY",
                new BigDecimal("1000"),
                new BigDecimal("0"),
                new BigDecimal("48.00"),
                BigDecimal.ONE,
                "ck_transactions_amounts")),
        arguments(
            "转出→转入的汇率是负数",
            new BadRow(
                "转出→转入的汇率是负数",
                "TRANSFER",
                false,
                true,
                "AUTO",
                null,
                "CNY",
                new BigDecimal("1000"),
                BigDecimal.ONE,
                new BigDecimal("48.00"),
                new BigDecimal("-0.1"),
                "ck_transactions_amounts")),
        arguments(
            "汇率的来源是 HAND",
            new BadRow(
                "汇率的来源是 HAND",
                "EXPENSE",
                true,
                false,
                "HAND",
                null,
                null,
                null,
                null,
                null,
                null,
                "ck_transactions_exchange_rate_source")));
  }

  @Test
  @DisplayName("物理删除转账行不报外键违规，指向它的损益行连带删掉（FX-D04）")
  void deletingTransferCascadesToItsGainLossRow() {
    // FX-D04（需求 34；设计 1.4.5、3.2 节）：fk_transactions_related 带 ON DELETE CASCADE——
    // 两条按批清除路径不必先删损益行
    Scene scene = newScene();
    UUID transferId = UUID.randomUUID();
    insertTransferRow(scene, transferId);
    UUID gainLossId = UUID.randomUUID();
    insertTransactionRow(
        gainLossId,
        scene.ledgerId(),
        "EXPENSE",
        "FX_GAIN_LOSS",
        "AUTO",
        new BigDecimal("0.50"),
        BigDecimal.ONE,
        new BigDecimal("0.50"),
        null,
        scene.categoryId(),
        scene.accountB(),
        null,
        null,
        null,
        null,
        null,
        null,
        transferId);

    assertThatCode(() ->
            jdbcTemplate.update(
                "DELETE FROM transactions WHERE id = ?::uuid", transferId.toString()))
        .doesNotThrowAnyException();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT count(*) FROM transactions WHERE id = ?::uuid",
                Integer.class,
                gainLossId.toString()))
        .as("损益行随转账行的物理删除连带删掉")
        .isZero();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("rowsViolatingByType")
  @DisplayName("ck_transactions_by_type 的扩展：转账缺两腿、收支带两腿、损益行缺关联、普通行带关联都被拒绝（FX-D05）")
  void byTypeExtensionRejectsFourInvalidShapes(String description, ByTypeRow row) {
    // FX-D05（设计 1.4.1、3.2 节）：转账行的五个两腿列全非空，收入支出行全空；
    // 损益行必有 related_transaction_id 且无实扣，其余行必无
    Scene scene = newScene();
    UUID transferId = UUID.randomUUID();
    insertTransferRow(scene, transferId);
    DataIntegrityViolationException thrown =
        catchViolation(() ->
            insertTransactionRow(
                UUID.randomUUID(),
                scene.ledgerId(),
                row.type(),
                row.rowSource(),
                "AUTO",
                new BigDecimal("10"),
                BigDecimal.ONE,
                new BigDecimal("10.00"),
                null,
                row.categoryId() ? scene.categoryId() : null,
                scene.accountA(),
                row.toAccountId() ? scene.accountB() : null,
                row.toCurrencyCode(),
                row.toAmount(),
                row.toExchangeRate(),
                row.toBaseAmount(),
                row.conversionRate(),
                row.relatedTransactionId() ? transferId : null));
    assertThat(thrown).as("这一行应当被拒绝：%s", description).isNotNull();
    assertThat(thrown.getMessage()).contains("ck_transactions_by_type");
  }

  /** FX-D05 的行：每行只违反 by_type 的扩展分支（普通行带关联时指向真实的转账行，失败不落在外键上）。 */
  record ByTypeRow(
      String description,
      String type,
      String rowSource,
      boolean categoryId,
      boolean toAccountId,
      String toCurrencyCode,
      BigDecimal toAmount,
      BigDecimal toExchangeRate,
      BigDecimal toBaseAmount,
      BigDecimal conversionRate,
      boolean relatedTransactionId) {}

  static Stream<Arguments> rowsViolatingByType() {
    return Stream.of(
        arguments(
            "转账行缺 conversion_rate",
            new ByTypeRow(
                "转账行缺 conversion_rate",
                "TRANSFER",
                "MANUAL",
                false,
                true,
                "CNY",
                new BigDecimal("1000"),
                BigDecimal.ONE,
                new BigDecimal("48.00"),
                null,
                false)),
        arguments(
            "收入支出行带 to_amount",
            new ByTypeRow(
                "收入支出行带 to_amount",
                "EXPENSE",
                "MANUAL",
                true,
                false,
                null,
                new BigDecimal("10"),
                null,
                null,
                null,
                false)),
        arguments(
            "损益行缺 related_transaction_id",
            new ByTypeRow(
                "损益行缺 related_transaction_id",
                "EXPENSE",
                "FX_GAIN_LOSS",
                true,
                false,
                null,
                null,
                null,
                null,
                null,
                false)),
        arguments(
            "普通支出行带 related_transaction_id",
            new ByTypeRow(
                "普通支出行带 related_transaction_id",
                "EXPENSE",
                "MANUAL",
                true,
                false,
                null,
                null,
                null,
                null,
                null,
                true)));
  }

  @Test
  @DisplayName("复合外键把损益行的关联圈在本账本里：指向别的账本的转账行被拒绝（TRF-D01）")
  void compositeForeignKeyKeepsRelatedTransactionWithinLedger() {
    // TRF-D01（设计 1.4.1、3.2 节）：fk_transactions_related 是 (related_transaction_id, ledger_id) 的复合外键，
    // 指向的转账行必须在本账本里
    Scene ledgerP = newScene();
    Scene ledgerQ = newScene();
    UUID transferInQ = UUID.randomUUID();
    insertTransferRow(ledgerQ, transferInQ);
    UUID transferInP = UUID.randomUUID();
    insertTransferRow(ledgerP, transferInP);

    // P 的损益行指向 Q 的转账行：(related, P) 对不上 (id, Q)，fk_transactions_related 拒绝
    assertThatThrownBy(() ->
            insertTransactionRow(
                UUID.randomUUID(),
                ledgerP.ledgerId(),
                "EXPENSE",
                "FX_GAIN_LOSS",
                "AUTO",
                new BigDecimal("0.50"),
                BigDecimal.ONE,
                new BigDecimal("0.50"),
                null,
                ledgerP.categoryId(),
                ledgerP.accountB(),
                null,
                null,
                null,
                null,
                null,
                null,
                transferInQ))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_transactions_related");
    // 指向本账本的转账行可以插
    assertThatCode(() ->
            insertTransactionRow(
                UUID.randomUUID(),
                ledgerP.ledgerId(),
                "EXPENSE",
                "FX_GAIN_LOSS",
                "AUTO",
                new BigDecimal("0.50"),
                BigDecimal.ONE,
                new BigDecimal("0.50"),
                null,
                ledgerP.categoryId(),
                ledgerP.accountB(),
                null,
                null,
                null,
                null,
                null,
                null,
                transferInP))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName(
      "两条新索引都在：损益按转账找的 ix_transactions_related_transaction_id、转入币种的 ix_transactions_to_currency_code（TRF-D02）")
  void twoNewIndexesExist() {
    // TRF-D02（设计 3.3 节）：V0018 建的两条索引；列对照在 SchemaMatchesDesignMigrationTest
    for (String indexName :
        List.of("ix_transactions_related_transaction_id", "ix_transactions_to_currency_code")) {
      assertThat(
              jdbcTemplate.queryForObject(
                  "SELECT count(*) FROM pg_indexes WHERE schemaname = current_schema()"
                      + " AND tablename = 'transactions' AND indexname = ?",
                  Integer.class,
                  indexName))
          .as("索引 %s 在", indexName)
          .isEqualTo(1);
    }
  }

  // ---------------------------------------------------------------- 造数和断言的辅助

  /** 一套可直接插交易行的底子：用户、个人账本、两个现金账户（人民币）、一个支出分类。 */
  private record Scene(UUID ledgerId, UUID accountA, UUID accountB, UUID categoryId) {}

  private Scene newScene() {
    UUID userId = UUID.randomUUID();
    UUID ledgerId = UUID.randomUUID();
    UUID accountA = UUID.randomUUID();
    UUID accountB = UUID.randomUUID();
    UUID categoryId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "fxmc" + UUID.randomUUID().toString().substring(0, 8),
        T0,
        T0);
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, 'PERSONAL', '多币种用账本', 'default', 'CNY', 'ACTIVE', NULL, ?::uuid, NULL, ?, ?)
        """,
        ledgerId.toString(),
        userId.toString(),
        T0,
        T0);
    for (UUID accountId : List.of(accountA, accountB)) {
      jdbcTemplate.update(
          """
          INSERT INTO accounts (id, ledger_id, name, type, currency_code, icon, opening_balance,
              opening_date, status, sort_order, created_by, created_at, updated_at)
          VALUES (?::uuid, ?::uuid, ?, 'CASH', 'CNY', 'icon', 0, DATE '2026-12-01', 'ACTIVE', 1, NULL, ?, ?)
          """,
          accountId.toString(),
          ledgerId.toString(),
          "现金" + UUID.randomUUID().toString().substring(0, 8),
          T0,
          T0);
    }
    jdbcTemplate.update(
        """
        INSERT INTO categories (id, ledger_id, type, parent_id, name, icon,
            is_passive_income, is_principal_flow, is_preset, status, sort_order,
            created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, 'EXPENSE', NULL, ?, NULL, false, false, true, 'ACTIVE', 1, NULL, ?, ?)
        """,
        categoryId.toString(),
        ledgerId.toString(),
        "餐饮" + UUID.randomUUID().toString().substring(0, 8),
        T0,
        T0);
    createdLedgers.add(ledgerId);
    return new Scene(ledgerId, accountA, accountB, categoryId);
  }

  /** 直接插一行合规的转账行（人民币两腿：to 金额 1000、转入腿汇率 1、conversion_rate 1，损益行的指向目标）。 */
  private void insertTransferRow(Scene scene, UUID transferId) {
    insertTransactionRow(
        transferId,
        scene.ledgerId(),
        "TRANSFER",
        "MANUAL",
        "AUTO",
        new BigDecimal("100"),
        BigDecimal.ONE,
        new BigDecimal("100.00"),
        null,
        null,
        scene.accountA(),
        scene.accountB(),
        "CNY",
        new BigDecimal("1000"),
        BigDecimal.ONE,
        new BigDecimal("1000.00"),
        BigDecimal.ONE,
        null);
  }

  /**
   * 直接插一行交易（public schema）：列照 V0018 之后的形状，每个用例只把要违反的列换成坏值，其余保持合规。 币种人民币、交易日期
   * 2026-12-20、备注和成员空、本金空、创建人空。
   */
  private void insertTransactionRow(
      UUID id,
      UUID ledgerId,
      String type,
      String source,
      String exchangeRateSource,
      BigDecimal amount,
      BigDecimal exchangeRate,
      BigDecimal baseAmount,
      BigDecimal settledAmount,
      UUID categoryId,
      UUID accountId,
      UUID toAccountId,
      String toCurrencyCode,
      BigDecimal toAmount,
      BigDecimal toExchangeRate,
      BigDecimal toBaseAmount,
      BigDecimal conversionRate,
      UUID relatedTransactionId) {
    jdbcTemplate.update(
        """
        INSERT INTO transactions (id, ledger_id, type, amount, currency_code, exchange_rate,
            base_amount, principal_amount, transaction_date, category_id, account_id,
            to_account_id, member_profile_id, note, source, exchange_rate_source, settled_amount,
            to_currency_code, to_amount, to_exchange_rate, to_base_amount, conversion_rate,
            related_transaction_id, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?, 'CNY', ?, ?, NULL, ?, ?::uuid, ?::uuid, ?::uuid,
            NULL, NULL, ?, ?, ?, ?, ?, ?, ?, ?, ?::uuid, NULL, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        type,
        amount,
        exchangeRate,
        baseAmount,
        java.sql.Date.valueOf(DEC_20),
        categoryId == null ? null : categoryId.toString(),
        accountId.toString(),
        toAccountId == null ? null : toAccountId.toString(),
        source,
        exchangeRateSource,
        settledAmount,
        toCurrencyCode,
        toAmount,
        toExchangeRate,
        toBaseAmount,
        conversionRate,
        relatedTransactionId == null ? null : relatedTransactionId.toString(),
        T0,
        T0);
  }

  /** 读临时 schema 里一行的八个新列加类型、币种、汇率和本位币金额，按标识查。 */
  private Map<String, Object> queryRowById(String schema, UUID id) {
    return jdbcTemplate.queryForMap(
        "SELECT type, currency_code, amount, exchange_rate, base_amount, exchange_rate_source,"
            + " settled_amount, to_currency_code, to_amount, to_exchange_rate, to_base_amount,"
            + " conversion_rate, related_transaction_id"
            + " FROM "
            + schema
            + ".transactions WHERE id = ?::uuid",
        id.toString());
  }

  /** 捕获插行时抛的数据完整性违例，不抛时返回空（表驱动的用例断言用）。 */
  private DataIntegrityViolationException catchViolation(Runnable insert) {
    try {
      insert.run();
      return null;
    } catch (DataIntegrityViolationException e) {
      return e;
    }
  }

  // ---------------------------------------------------------------- 临时 schema（FX-D01）的造数

  /** 在临时 schema 里插一行用户（账本的归属要过 ck_ledgers_owner_or_family）。 */
  private void insertTempUser(String schema, UUID userId) {
    jdbcTemplate.update(
        "INSERT INTO "
            + schema
            + ".users (id, username, password_hash, nickname, status,"
            + " is_password_change_required, failed_login_count, created_at, updated_at)"
            + " VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)",
        userId.toString(),
        "fx" + UUID.randomUUID().toString().substring(0, 8),
        T0,
        T0);
  }

  private void insertTempLedger(String schema, UUID ledgerId, UUID ownerUserId) {
    jdbcTemplate.update(
        "INSERT INTO "
            + schema
            + ".ledgers (id, type, name, icon, base_currency, status,"
            + " family_id, owner_user_id, created_by, created_at, updated_at)"
            + " VALUES (?::uuid, 'PERSONAL', '回填用账本', 'default', 'CNY', 'ACTIVE', NULL, ?::uuid, NULL, ?, ?)",
        ledgerId.toString(),
        ownerUserId.toString(),
        T0,
        T0);
  }

  private void insertTempAccount(String schema, UUID accountId, UUID ledgerId) {
    jdbcTemplate.update(
        "INSERT INTO "
            + schema
            + ".accounts (id, ledger_id, name, type, currency_code, icon,"
            + " opening_balance, opening_date, status, sort_order, created_by, created_at, updated_at)"
            + " VALUES (?::uuid, ?::uuid, ?, 'CASH', 'CNY', 'icon', 0, DATE '2026-12-01', 'ACTIVE', 1, NULL, ?, ?)",
        accountId.toString(),
        ledgerId.toString(),
        "现金" + UUID.randomUUID().toString().substring(0, 8),
        T0,
        T0);
  }

  private void insertTempCategory(String schema, UUID categoryId, UUID ledgerId) {
    jdbcTemplate.update(
        "INSERT INTO "
            + schema
            + ".categories (id, ledger_id, type, parent_id, name, icon,"
            + " is_passive_income, is_principal_flow, is_preset, status, sort_order,"
            + " created_by, created_at, updated_at)"
            + " VALUES (?::uuid, ?::uuid, 'EXPENSE', NULL, ?, NULL, false, false, true, 'ACTIVE', 1, NULL, ?, ?)",
        categoryId.toString(),
        ledgerId.toString(),
        "餐饮" + UUID.randomUUID().toString().substring(0, 8),
        T0,
        T0);
  }

  /**
   * 在临时 schema 里插一行“老样子”的交易（列照 V0010 + V0014，没有 V0018 的八个新列）： 币种人民币、金额 10、汇率 1、来源 MANUAL、日期
   * 2026-12-20、创建人空。
   */
  private void insertOldStyleRow(
      String schema,
      UUID id,
      UUID ledgerId,
      String type,
      UUID accountId,
      UUID toAccountId,
      UUID categoryId) {
    jdbcTemplate.update(
        "INSERT INTO "
            + schema
            + ".transactions (id, ledger_id, type, amount, currency_code,"
            + " exchange_rate, base_amount, principal_amount, transaction_date, category_id,"
            + " account_id, to_account_id, member_profile_id, note, source, created_by,"
            + " created_at, updated_at)"
            + " VALUES (?::uuid, ?::uuid, ?, 10, 'CNY', 1, 10.00, NULL, ?, ?::uuid, ?::uuid,"
            + " ?::uuid, NULL, NULL, 'MANUAL', NULL, ?, ?)",
        id.toString(),
        ledgerId.toString(),
        type,
        java.sql.Date.valueOf(DEC_20),
        categoryId == null ? null : categoryId.toString(),
        accountId.toString(),
        toAccountId == null ? null : toAccountId.toString(),
        T0,
        T0);
  }
}
