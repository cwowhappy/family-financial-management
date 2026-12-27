package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.FundAccountErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.FundAccountException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;

/**
 * 资金账户（FS-ACT-01 到 04，设计 1.2 节）。账本里的账户：现金、储蓄卡、第三方支付、储值账户和信用卡。
 *
 * <p>账户类别不存，由类型算出（{@link #category()}）；余额和欠款不落库，由交易汇总算出（决策 02，计划 Task 3）。 归属的账本只持标识，账本内不重名由 {@code
 * ux_accounts_ledger_id_name} 兜底。信用卡的条款（{@link CreditTerms}）只在信用卡上有， 其余类型为空，数据库的 CHECK 约束兜底（设计 3.2
 * 节）。
 *
 * <p>标识在构造时由应用生成（决策 13），主键由应用赋值，所以带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或 merge。时间由调用方传入： 工厂方法和每个修改方法都带
 * {@code now}，聚合里不存时钟， {@code @PrePersist}、{@code @PostLoad} 只补“已保存”的标记（照
 * account/domain/Session.java 的写法，设计 1.2 节）。
 */
@Entity
@Table(name = "accounts")
public class Account {

  /** 名称的上限：20 个字，和迁移的列宽一致（FS-ACT-01 输入字段）。 */
  private static final int NAME_MAX_CODE_POINTS = 20;

  @Id private UUID id;

  /** 归属的账本（外键 ledger_id，设计 3.2 节）。 */
  @Column(name = "ledger_id", nullable = false)
  private UUID ledgerId;

  @Column(name = "name", length = 20, nullable = false)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false)
  private AccountType type;

  /** 币种，外键到 currencies.code（设计 3.2 节）。必须是账本启用的币种，由应用服务核对（FS-ACT-01）。 */
  @Column(name = "currency_code", length = 3, nullable = false)
  private String currencyCode;

  /** 图标：预置图标集里的键，不传时按类型取默认的键（设计 3.3 节）。 */
  @Column(name = "icon", length = 64, nullable = false)
  private String icon;

  /** 期初余额：记账之前的余额，可以为负（FS-ACT-02；验收 9）。余额本身不落库，落的只是期初（决策 02）。 */
  @Column(name = "opening_balance", nullable = false, precision = 19, scale = 4)
  private BigDecimal openingBalance;

  @Column(name = "opening_date", nullable = false)
  private LocalDate openingDate;

  /** 信用卡的条款，其余类型为空（设计 3.2 节的四个列）。 */
  @Column(name = "credit_limit", precision = 19, scale = 4)
  private BigDecimal creditLimit;

  @JdbcTypeCode(Types.SMALLINT)
  @Column(name = "statement_day")
  private Integer statementDay;

  @JdbcTypeCode(Types.SMALLINT)
  @Column(name = "due_day")
  private Integer dueDay;

  @Column(name = "min_payment_ratio", precision = 9, scale = 6)
  private BigDecimal minPaymentRatio;

  @Enumerated(EnumType.STRING)
  @Column(name = "status", nullable = false)
  private AccountStatus status;

  /** 在账本里的排序，列表按它排（FS-ACT-01 处理逻辑第 1 步：新建的排在最后，值由应用服务算好传入）。 */
  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  /** 创建人，系统生成的示例账本为空（设计 3.2 节）。 */
  @Column(name = "created_by")
  private UUID createdBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected Account() {}

  /**
   * 新建账户（FS-ACT-01 处理逻辑第 1、2 步）：状态正常，{@code icon} 为空时按类型填默认的键， 期初余额和期初日期照传入的值。
   *
   * <p>类型是信用卡时条款必填（缺了抛 {@code VALIDATION_FAILED}，明细里每个缺的字段一项 {@code REQUIRED}）， 其余类型不能带条款。有没有交易、排序取
   * 多少、币种是否启用都由应用服务先核对（FS-ACT-01、设计 1.2 节）。
   *
   * @param id 账户的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param name 名称，1 到 20 个字
   * @param type 账户的类型，决定类别
   * @param currency 币种，账本启用的币种
   * @param icon 图标，为空时按类型取默认的键
   * @param sortOrder 排序，新建的账户排在最后（账本里现有最大值加 1，没有账户时是 0）
   * @param openingBalance 期初余额，可以为负、为 0
   * @param openingDate 期初日期
   * @param terms 信用卡的条款，其余类型传 {@code null}
   * @param createdBy 创建人，系统生成的账户为空
   * @param now 创建的时刻，创建时间和修改时间都取它
   */
  public static Account create(
      UUID id,
      UUID ledgerId,
      String name,
      AccountType type,
      String currency,
      String icon,
      int sortOrder,
      Money openingBalance,
      LocalDate openingDate,
      CreditTerms terms,
      UUID createdBy,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(type, "账户类型不能为空");
    Objects.requireNonNull(currency, "币种不能为空");
    Objects.requireNonNull(openingBalance, "期初余额不能为空");
    Objects.requireNonNull(openingDate, "期初日期不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    Account account = new Account();
    account.id = id;
    account.ledgerId = ledgerId;
    account.type = type;
    account.currencyCode = currency;
    account.openingBalance = openingBalance.amount();
    account.openingDate = openingDate;
    account.status = AccountStatus.ACTIVE;
    account.sortOrder = sortOrder;
    account.createdBy = createdBy;
    account.createdAt = now;
    account.updatedAt = now;
    account.name = checkName(name);
    account.icon = resolveIcon(icon, type);
    applyTerms(account, checkTerms(type, terms));
    return account;
  }

  /** 按类型的默认图标键（设计 3.3 节）：类型名转小写、下划线变连字符。 cash、debit-card、third-party、stored-value、credit-card。 */
  public static String defaultIconKey(AccountType type) {
    Objects.requireNonNull(type, "账户类型不能为空");
    return type.name().toLowerCase(Locale.ROOT).replace('_', '-');
  }

  /** 账户的类别：信用卡是信用账户，其余都是现金账户（FS-ACT-01 处理逻辑第 2 步）。 */
  public AccountCategory category() {
    return type == AccountType.CREDIT_CARD ? AccountCategory.CREDIT : AccountCategory.CASH;
  }

  /** 是否现金账户（记账时只认现金账户，FS-TXN-01）。 */
  public boolean isCash() {
    return category() == AccountCategory.CASH;
  }

  /** 是否状态正常（没归档）。 */
  public boolean isActive() {
    return status == AccountStatus.ACTIVE;
  }

  /**
   * 改名称、图标、排序和信用卡的条款（FS-ACT-01 处理逻辑第 3 步）：已归档的账户也可以改（验收 5）。 图标为空时按类型取默认的键；条款的规则和新建一样。
   *
   * <p>类型和币种不在修改的范围里，要改走 {@link #changeTypeAndCurrency}。
   */
  public void updateDetails(
      String name, String icon, int sortOrder, CreditTerms terms, Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    this.name = checkName(name);
    this.icon = resolveIcon(icon, type);
    this.sortOrder = sortOrder;
    applyTerms(this, checkTerms(type, terms));
    this.updatedAt = now;
  }

  /**
   * 改类型和币种（FS-ACT-01 处理逻辑第 4、5 步，ACT-R01、ACT-R02）：有没有交易由应用服务查了告诉它。 有交易时，改币种、改成信用卡或者从信用卡改成别的类型 抛
   * {@code ACT_TYPE_OR_CURRENCY_LOCKED}； 现金账户之间改类型（比如储蓄卡改成第三方支付）照常允许。
   *
   * <p>类型和信用卡的条款在同一步里改到一致（ACT-U06、ACT-I30）：改成的类型是信用卡时 {@code terms} 必须是完整的条款（校验和 {@link #create}
   * 一致），改完账户就带着这组条款； 改成的类型不是信用卡时 {@code terms} 必须为空（传了非空的条款按“只有信用卡能带条款”拦下）， 改出信用卡后条款清空。
   */
  public void changeTypeAndCurrency(
      AccountType type, String currency, boolean hasTransactions, CreditTerms terms, Instant now) {
    Objects.requireNonNull(type, "账户类型不能为空");
    Objects.requireNonNull(currency, "币种不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    boolean changingCreditCategory = isCreditCard() != (type == AccountType.CREDIT_CARD);
    if (hasTransactions && (changingCreditCategory || !currency.equals(this.currencyCode))) {
      throw new FundAccountException(
          FundAccountErrorCode.ACT_TYPE_OR_CURRENCY_LOCKED, "这个账户已经有交易，不能再改币种，也不能改成或改出信用卡");
    }
    CreditTerms checkedTerms = checkTerms(type, terms);
    this.type = type;
    this.currencyCode = currency;
    applyTerms(this, checkedTerms);
    this.updatedAt = now;
  }

  /**
   * 改期初余额和期初日期（FS-ACT-02）：日期晚于今天抛 {@code ACT_OPENING_DATE_IN_FUTURE}， 晚于最早的一笔交易抛 {@code
   * ACT_OPENING_DATE_AFTER_TRANSACTIONS}（等于最早那笔的日期可以）； 账户已归档时不能改（传来的值和原有的一样才放行，否则抛 {@code
   * ACT_ARCHIVED}）。最早的一笔交易由应用服务查了传入，没有交易传 {@code Optional.empty()}。
   */
  public void changeOpening(
      Money openingBalance,
      LocalDate openingDate,
      LocalDate today,
      Optional<LocalDate> earliestTransactionDate,
      Instant now) {
    Objects.requireNonNull(openingBalance, "期初余额不能为空");
    Objects.requireNonNull(openingDate, "期初日期不能为空");
    Objects.requireNonNull(today, "今天的日期不能为空");
    Objects.requireNonNull(earliestTransactionDate, "最早的一笔交易的日期不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == AccountStatus.ARCHIVED
        && (openingBalance.compareTo(getOpeningBalance()) != 0
            || !openingDate.equals(this.openingDate))) {
      throw new FundAccountException(FundAccountErrorCode.ACT_ARCHIVED, "账户已归档，先取消归档再改期初");
    }
    if (openingDate.isAfter(today)) {
      throw new FundAccountException(FundAccountErrorCode.ACT_OPENING_DATE_IN_FUTURE, "期初日期不能晚于今天");
    }
    if (earliestTransactionDate.isPresent() && openingDate.isAfter(earliestTransactionDate.get())) {
      throw new FundAccountException(
          FundAccountErrorCode.ACT_OPENING_DATE_AFTER_TRANSACTIONS, "期初日期不能晚于已有的交易");
    }
    this.openingBalance = openingBalance.amount();
    this.openingDate = openingDate;
    this.updatedAt = now;
  }

  /**
   * 归档（FS-ACT-04）：状态改为已归档。信用卡的期初欠款不为 0 时抛 {@code ACT_CREDIT_OUTSTANDING}。 已经归档的保持不变（幂等，ACT-U11a）。
   */
  public void archive(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == AccountStatus.ARCHIVED) {
      return;
    }
    if (isCreditCard() && openingBalance.compareTo(BigDecimal.ZERO) != 0) {
      throw new FundAccountException(
          FundAccountErrorCode.ACT_CREDIT_OUTSTANDING, "这张信用卡还有欠款，结清之后才能归档");
    }
    status = AccountStatus.ARCHIVED;
    updatedAt = now;
  }

  /** 取消归档（FS-ACT-04 第 5 步）：状态改回正常。已经正常的保持不变（幂等，ACT-U11a）。 */
  public void unarchive(Instant now) {
    Objects.requireNonNull(now, "当前时间不能为空");
    if (status == AccountStatus.ACTIVE) {
      return;
    }
    status = AccountStatus.ACTIVE;
    updatedAt = now;
  }

  public UUID getId() {
    return id;
  }

  public UUID getLedgerId() {
    return ledgerId;
  }

  public String getName() {
    return name;
  }

  public AccountType getType() {
    return type;
  }

  public String getCurrencyCode() {
    return currencyCode;
  }

  public String getIcon() {
    return icon;
  }

  /** 期初余额，带账户的币种。 */
  public Money getOpeningBalance() {
    return new Money(openingBalance, currencyCode);
  }

  public LocalDate getOpeningDate() {
    return openingDate;
  }

  /** 信用卡的条款，其余类型为空。 */
  public Optional<CreditTerms> getCreditTerms() {
    if (creditLimit == null) {
      return Optional.empty();
    }
    return Optional.of(new CreditTerms(creditLimit, statementDay, dueDay, minPaymentRatio));
  }

  public AccountStatus getStatus() {
    return status;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  /** 创建人，系统生成的账户为空。 */
  public Optional<UUID> getCreatedBy() {
    return Optional.ofNullable(createdBy);
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  /** 聚合是否还没有保存过：仓储的实现用它决定 persist 还是 merge（主键由应用赋值，决策 13）。 */
  public boolean isNew() {
    return !persisted;
  }

  @PrePersist
  void onCreate() {
    persisted = true;
  }

  /** 从数据库读出时不经过构造方法，“已保存”的标记要在这里补回来。 */
  @PostLoad
  void onLoad() {
    persisted = true;
  }

  /** 是否信用卡。 */
  private boolean isCreditCard() {
    return type == AccountType.CREDIT_CARD;
  }

  /** 核对名称：1 到 20 个字（FS-ACT-01 输入字段；接口边缘还有 Bean Validation 兜着，这里再拦一遍）。 */
  private static String checkName(String name) {
    Objects.requireNonNull(name, "名称不能为空");
    if (name.isBlank()) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "名称不能为空",
          List.of(new ErrorDetail("name", "NOT_BLANK", "名称不能为空")));
    }
    if (name.codePointCount(0, name.length()) > NAME_MAX_CODE_POINTS) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "名称最多 20 个字",
          List.of(new ErrorDetail("name", "SIZE", "名称最多 20 个字")));
    }
    return name;
  }

  /** 核对条款：信用卡必填（缺了每个字段一项 REQUIRED），其余类型不能带（设计 1.2 节、2.3 节）。 */
  private static CreditTerms checkTerms(AccountType type, CreditTerms terms) {
    if (type == AccountType.CREDIT_CARD && terms == null) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "信用卡必须提供条款（额度、账单日、还款日）",
          List.of(
              new ErrorDetail("creditLimit", "REQUIRED", "额度必须提供"),
              new ErrorDetail("statementDay", "REQUIRED", "账单日必须提供"),
              new ErrorDetail("dueDay", "REQUIRED", "还款日必须提供")));
    }
    if (type != AccountType.CREDIT_CARD && terms != null) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "只有信用卡能带信用卡条款",
          List.of(new ErrorDetail("terms", "UNEXPECTED", "只有信用卡能带信用卡条款")));
    }
    return terms;
  }

  /** 条款为空时清空四个列，不为空时照值展开。 */
  private static void applyTerms(Account account, CreditTerms terms) {
    if (terms == null) {
      account.creditLimit = null;
      account.statementDay = null;
      account.dueDay = null;
      account.minPaymentRatio = null;
      return;
    }
    account.creditLimit = terms.creditLimit();
    account.statementDay = terms.statementDay();
    account.dueDay = terms.dueDay();
    account.minPaymentRatio = terms.minPaymentRatio();
  }

  /** 图标为空时按类型取默认的键（设计 3.3 节）。 */
  private static String resolveIcon(String icon, AccountType type) {
    return icon == null || icon.isBlank() ? defaultIconKey(type) : icon;
  }
}
