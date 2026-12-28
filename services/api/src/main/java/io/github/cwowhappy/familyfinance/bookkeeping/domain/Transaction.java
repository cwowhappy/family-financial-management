package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.TransactionException;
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
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * 交易（FS-TXN-01、03、06，设计 1.3 节）：记一笔的收入、支出和现金账户之间的转账。
 *
 * <p>记一笔用 {@link #record}（收入、支出），转账用 {@link #transfer}：两个工厂各自只收自己类型的字段， 转账没有分类、收入支出没有转入账户，由 {@code
 * ck_transactions_by_type} 兜底。本位币金额 = 原币金额 × 汇率， {@code HALF_UP}
 * 保留两位（GR-13）；分类带本金往来标记时本金金额等于金额（GR-10、BR-12）。 归属的账本和引用的账户、分类只持标识，跨聚合的规则（账户和分类能不能用、日期和期初）在 {@code
 * TransactionPolicyDomainService}（设计 1.3 节）。
 *
 * <p>标识在构造时由应用生成（决策 13），主键由应用赋值，所以带一个瞬态的“是否已保存”标记， 仓储的实现据此选 persist 或 merge。时间由调用方传入：工厂方法和每个修改方法都带
 * {@code now}， 聚合里不存时钟，{@code @PrePersist}、{@code @PostLoad} 只补“已保存”的标记（设计 1.2 节）。
 * 删除是逻辑删除（GR-18）：记删除的时间和删除人，已删除的再删不变。
 */
@Entity
@Table(name = "transactions")
public class Transaction {

  @Id private UUID id;

  /** 归属的账本（外键 ledger_id，设计 3.2 节）。 */
  @Column(name = "ledger_id", nullable = false)
  private UUID ledgerId;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false)
  private TransactionType type;

  /** 原币金额的数额（amount 列，带精度；币种在 currency_code 列，读出来再组成 {@link Money}）。 */
  @Column(name = "amount", nullable = false, precision = 19, scale = 4)
  private BigDecimal amount;

  /** 原币的币种，外键到 currencies.code（设计 3.2 节）。Task 6 起取自资金账户的币种。 */
  @Column(name = "currency_code", length = 3, nullable = false)
  private String currencyCode;

  /** 汇率：1 单位原币等于 exchange_rate 单位本位币（Money.convert 的方向）。本位币等于原币的币种时是 1。 */
  @Column(name = "exchange_rate", nullable = false, precision = 24, scale = 10)
  private BigDecimal exchangeRate;

  /** 本位币金额（GR-13）：原币金额 × 汇率，HALF_UP 保留两位。 */
  @Column(name = "base_amount", nullable = false, precision = 19, scale = 2)
  private BigDecimal baseAmount;

  /** 本金金额（GR-10）：分类带本金往来标记时等于金额，否则为空（转账没有本金金额）。 */
  @Column(name = "principal_amount", precision = 19, scale = 4)
  private BigDecimal principalAmount;

  @Column(name = "transaction_date", nullable = false)
  private LocalDate transactionDate;

  /** 分类（收入、支出必填，转账为空；复合外键 (category_id, ledger_id)，设计 3.2 节）。 */
  @Column(name = "category_id")
  private UUID categoryId;

  /** 资金账户（收入的收款账户、支出的付款账户、转账的转出账户；复合外键 (account_id, ledger_id)，设计 3.2 节）。 */
  @Column(name = "account_id", nullable = false)
  private UUID accountId;

  /** 转入账户，只有转账有（复合外键 (to_account_id, ledger_id)，设计 3.2 节）。 */
  @Column(name = "to_account_id")
  private UUID toAccountId;

  /**
   * 成员档案（家庭账本里的流水记的成员，设计 1.5 节；决策 07）：列可空——个人账本的流水永远是空， 必填与否取决于账本的类型，由应用服务判。跨聚合按标识引用（外键
   * member_profile_id，F-004 的 V0014）， 档案的归属（是不是这个账本所属家庭的）和能不能用也由应用服务核对（{@code
   * MemberProfileAccess}），这里不查。
   */
  @Column(name = "member_profile_id")
  private UUID memberProfileId;

  /** 备注，最长 200 字（FS-TXN-01 输入字段）。 */
  @Column(name = "note", length = 200)
  private String note;

  /** 来源（GR-22）：这次只有手动，系统生成的交易随各自的功能进来。 */
  @Enumerated(EnumType.STRING)
  @Column(name = "source", nullable = false)
  private TransactionSource source;

  /** 记账人，系统生成的交易为空（设计 3.2 节）。 */
  @Column(name = "created_by")
  private UUID createdBy;

  /** 删除的时间（GR-18）：逻辑删除时才有，和删除人同时为空或同时非空。 */
  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Column(name = "deleted_by")
  private UUID deletedBy;

  private Instant createdAt;

  private Instant updatedAt;

  /** 是否已经保存过。不保存：主键由应用赋值（决策 13），仓储的实现用它区分 persist 和 merge。 */
  @Transient private transient boolean persisted;

  /** 给 JPA 用的构造，不对外。 */
  protected Transaction() {}

  /**
   * 记一笔收入或支出（FS-TXN-01 处理逻辑第 2、3、4 步）：金额大于 0，状态正常、来源为手动； 分类带本金往来标记时本金金额等于金额，否则为空；本位币金额 = 金额 ×
   * 汇率（{@code HALF_UP} 保留两位）。 转账不在这里，用 {@link #transfer}。
   *
   * <p>金额不是正数、日期缺字段、账户和分类缺字段抛 {@code VALIDATION_FAILED}（明细见设计 2.3 节的末段）； 传 {@link
   * TransactionType#TRANSFER} 是调用方的程序错误，抛 {@code IllegalArgumentException}。 引用的账户和分类能不能用由
   * TransactionPolicyDomainService 核对（设计 1.3 节），这里不查。
   *
   * @param id 交易的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param type 交易的类型，收入或支出
   * @param amount 原币金额，大于 0，币种取自资金账户（Task 6）
   * @param exchangeRate 汇率，币种等于本位币时是 1
   * @param transactionDate 交易日期
   * @param accountId 资金账户：收入的收款账户、支出的付款账户
   * @param categoryId 分类，和交易的类型一致
   * @param categoryIsPrincipalFlow 分类是否带本金往来标记（BR-12）
   * @param memberProfileId 成员档案（家庭账本里的流水记的成员，设计 1.5 节）：原样保存、不判空——个人账本的流水传空， 必填与否由应用服务按账本的类型判（决策 07）
   * @param note 备注，可空
   * @param createdBy 记账人，系统生成的交易为空
   * @param now 记账的时刻，记账时间和修改时间都取它
   */
  public static Transaction record(
      UUID id,
      UUID ledgerId,
      TransactionType type,
      Money amount,
      BigDecimal exchangeRate,
      LocalDate transactionDate,
      UUID accountId,
      UUID categoryId,
      boolean categoryIsPrincipalFlow,
      UUID memberProfileId,
      String note,
      UUID createdBy,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(type, "交易类型不能为空");
    Objects.requireNonNull(amount, "金额不能为空");
    Objects.requireNonNull(exchangeRate, "汇率不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (type == TransactionType.TRANSFER) {
      throw new IllegalArgumentException("record 只用于收入和支出，转账用 transfer");
    }
    checkAmount(amount);
    checkDate(transactionDate);
    checkRequired(accountId, "accountId", "资金账户必须提供");
    checkRequired(categoryId, "categoryId", "分类必须提供");
    Transaction transaction = new Transaction();
    transaction.id = id;
    transaction.ledgerId = ledgerId;
    transaction.type = type;
    transaction.principalAmount = categoryIsPrincipalFlow ? amount.amount() : null;
    transaction.transactionDate = transactionDate;
    transaction.accountId = accountId;
    transaction.categoryId = categoryId;
    transaction.toAccountId = null;
    transaction.memberProfileId = memberProfileId;
    transaction.note = note;
    transaction.source = TransactionSource.MANUAL;
    transaction.createdBy = createdBy;
    transaction.createdAt = now;
    transaction.updatedAt = now;
    applyAmount(transaction, amount, exchangeRate);
    return transaction;
  }

  /**
   * 记一笔转账（FS-TXN-03 处理逻辑第 1、4 步）：转出和转入不能相同（{@code TXN_SAME_ACCOUNT}）， 没有分类、本金金额为空；同币种时转入金额等于金额，汇率传
   * 1。收入和支出用 {@link #record}。
   *
   * <p>金额不是正数、日期或两个账户缺字段抛 {@code VALIDATION_FAILED}（明细见设计 2.3 节的末段）。 引用的两个账户能不能用、币种是否一致由
   * TransactionPolicyDomainService 核对（设计 1.3 节），这里不查。
   *
   * @param id 交易的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param amount 转出金额，按转出账户的币种，大于 0
   * @param exchangeRate 汇率，两个账户同币种时是 1
   * @param transactionDate 交易日期
   * @param fromAccountId 转出账户
   * @param toAccountId 转入账户，不能与转出账户相同
   * @param memberProfileId 成员档案（家庭账本里的流水记的成员，设计 1.5 节）：原样保存、不判空——转账固定记本人绑定的档案（应用服务判，决策 07），
   *     个人账本的流水传空
   * @param note 备注，可空
   * @param createdBy 记账人，系统生成的交易为空
   * @param now 记账的时刻，记账时间和修改时间都取它
   */
  public static Transaction transfer(
      UUID id,
      UUID ledgerId,
      Money amount,
      BigDecimal exchangeRate,
      LocalDate transactionDate,
      UUID fromAccountId,
      UUID toAccountId,
      UUID memberProfileId,
      String note,
      UUID createdBy,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(amount, "金额不能为空");
    Objects.requireNonNull(exchangeRate, "汇率不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    checkAmount(amount);
    checkDate(transactionDate);
    checkRequired(fromAccountId, "accountId", "转出账户必须提供");
    checkRequired(toAccountId, "toAccountId", "转入账户必须提供");
    if (fromAccountId.equals(toAccountId)) {
      throw new TransactionException(TransactionErrorCode.TXN_SAME_ACCOUNT, "转出和转入不能是同一个账户");
    }
    Transaction transaction = new Transaction();
    transaction.id = id;
    transaction.ledgerId = ledgerId;
    transaction.type = TransactionType.TRANSFER;
    transaction.transactionDate = transactionDate;
    transaction.categoryId = null;
    transaction.accountId = fromAccountId;
    transaction.toAccountId = toAccountId;
    transaction.principalAmount = null;
    transaction.memberProfileId = memberProfileId;
    transaction.note = note;
    transaction.source = TransactionSource.MANUAL;
    transaction.createdBy = createdBy;
    transaction.createdAt = now;
    transaction.updatedAt = now;
    applyAmount(transaction, amount, exchangeRate);
    return transaction;
  }

  /**
   * 编辑流水（FS-TXN-06 处理逻辑第 1、2 步；TXN-R03）：改金额、账户（转账是两个账户）、分类、日期和备注， 类型不能改——传进来的 {@code type} 和原来的不一样抛
   * {@code TXN_TYPE_IMMUTABLE}，对象不变； 本金金额按新分类的标记重算（FS-TXN-04 第 5 步），本位币金额按新金额和汇率重算。
   *
   * <p>编辑时接口的请求体带 {@code type}（设计 2.2 节：同新建，类型必须和原来一样）。缺必填项的明细和新建一致（设计 2.3 节的末段）；
   * 支出收入带了转入账户、转账带了分类，同样是 {@code VALIDATION_FAILED}（明细码 {@code UNEXPECTED}）。 引用改动之后能不能用由
   * TransactionPolicyDomainService.checkForChange 核对（设计 1.3 节），这里不查。
   * 已删除的交易不能再修改（聚合不变量的兜底；接口上对已删除的交易 {@code PUT} 是 404，由应用服务负责）。
   *
   * @param memberProfileId 成员档案（家庭账本里的流水记的成员，设计 1.5 节）：原样保存、不判空——必填与否由应用服务按账本的类型判（决策 07）， 个人账本的流水传空
   */
  public void change(
      TransactionType type,
      Money amount,
      BigDecimal exchangeRate,
      LocalDate transactionDate,
      UUID accountId,
      UUID toAccountId,
      UUID categoryId,
      boolean categoryIsPrincipalFlow,
      UUID memberProfileId,
      String note,
      Instant now) {
    Objects.requireNonNull(type, "交易类型不能为空");
    Objects.requireNonNull(amount, "金额不能为空");
    Objects.requireNonNull(exchangeRate, "汇率不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (isDeleted()) {
      throw new IllegalStateException("已删除的交易不能修改");
    }
    if (type != this.type) {
      throw new TransactionException(TransactionErrorCode.TXN_TYPE_IMMUTABLE, "交易的类型不能修改");
    }
    checkAmount(amount);
    checkDate(transactionDate);
    checkRequired(accountId, "accountId", "资金账户必须提供");
    if (type == TransactionType.TRANSFER) {
      checkRequired(toAccountId, "toAccountId", "转入账户必须提供");
      checkUnexpected(categoryId, "categoryId", "转账没有分类");
      this.categoryId = null;
      this.toAccountId = toAccountId;
    } else {
      checkRequired(categoryId, "categoryId", "分类必须提供");
      checkUnexpected(toAccountId, "toAccountId", "只有转账有转入账户");
      this.categoryId = categoryId;
      this.toAccountId = null;
    }
    this.principalAmount = categoryIsPrincipalFlow ? amount.amount() : null;
    this.transactionDate = transactionDate;
    this.accountId = accountId;
    this.memberProfileId = memberProfileId;
    this.note = note;
    this.updatedAt = now;
    applyAmount(this, amount, exchangeRate);
  }

  /** 逻辑删除（FS-TXN-06 处理逻辑第 4 步；GR-18）：记删除的时间和删除人。已经删除的保持不变（幂等，TXN-U09）。 */
  public void delete(Instant now, UUID userId) {
    Objects.requireNonNull(now, "当前时间不能为空");
    Objects.requireNonNull(userId, "删除人不能为空");
    if (deletedAt != null) {
      return;
    }
    deletedAt = now;
    deletedBy = userId;
    updatedAt = now;
  }

  public UUID getId() {
    return id;
  }

  public UUID getLedgerId() {
    return ledgerId;
  }

  public TransactionType getType() {
    return type;
  }

  /** 原币金额，带交易的币种。 */
  public Money getAmount() {
    return new Money(amount, currencyCode);
  }

  public BigDecimal getExchangeRate() {
    return exchangeRate;
  }

  /** 本位币金额（GR-13），本位币是账本的属性，需要币种时由调用方带上。 */
  public BigDecimal getBaseAmount() {
    return baseAmount;
  }

  /** 本金金额（GR-10），为空表示不是本金往来。 */
  public Optional<BigDecimal> getPrincipalAmount() {
    return Optional.ofNullable(principalAmount);
  }

  public LocalDate getTransactionDate() {
    return transactionDate;
  }

  /** 分类，转账没有。 */
  public Optional<UUID> getCategoryId() {
    return Optional.ofNullable(categoryId);
  }

  /** 资金账户：收入的收款账户、支出的付款账户、转账的转出账户。 */
  public UUID getAccountId() {
    return accountId;
  }

  /** 转入账户，只有转账有。 */
  public Optional<UUID> getToAccountId() {
    return Optional.ofNullable(toAccountId);
  }

  /** 成员档案（家庭账本里的流水记的成员，设计 1.5 节），个人账本的流水没有。 */
  public Optional<UUID> getMemberProfileId() {
    return Optional.ofNullable(memberProfileId);
  }

  /** 备注，可空。 */
  public Optional<String> getNote() {
    return Optional.ofNullable(note);
  }

  public TransactionSource getSource() {
    return source;
  }

  /** 记账人，系统生成的交易为空。 */
  public Optional<UUID> getCreatedBy() {
    return Optional.ofNullable(createdBy);
  }

  /** 删除的时间，没有删除过为空。 */
  public Optional<Instant> getDeletedAt() {
    return Optional.ofNullable(deletedAt);
  }

  /** 删除人，没有删除过为空。 */
  public Optional<UUID> getDeletedBy() {
    return Optional.ofNullable(deletedBy);
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  /** 是否已删除（GR-18）。 */
  public boolean isDeleted() {
    return deletedAt != null;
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

  /** 原币金额和币种、汇率、本位币金额四个值一起保存（代码规范 2.2）：本位币金额 = 金额 × 汇率，HALF_UP 保留两位（GR-13）。 */
  private static void applyAmount(Transaction transaction, Money amount, BigDecimal exchangeRate) {
    transaction.amount = amount.amount();
    transaction.currencyCode = amount.currency();
    transaction.exchangeRate = exchangeRate;
    transaction.baseAmount =
        amount.multiply(exchangeRate, Money.CONVERTED_SCALE, RoundingMode.HALF_UP).amount();
  }

  /** 金额必须是正数（FS-TXN-01 异常第 1 条；验收 24）。 */
  private static void checkAmount(Money amount) {
    if (amount.amount().signum() <= 0) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "金额必须是正数",
          List.of(new ErrorDetail("amount", "POSITIVE", "金额必须大于 0")));
    }
  }

  /** 交易日期必须提供（接口上缺了走 VALIDATION_FAILED 的明细码，设计 2.3 节的末段）。 */
  private static void checkDate(LocalDate transactionDate) {
    if (transactionDate == null) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          "交易日期必须提供",
          List.of(new ErrorDetail("transactionDate", "NOT_NULL", "交易日期必须提供")));
    }
  }

  /** 条件必填的字段缺了抛 VALIDATION_FAILED（REQUIRED，设计 2.3 节的末段）。 */
  private static void checkRequired(UUID value, String field, String message) {
    if (value == null) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          message,
          List.of(new ErrorDetail(field, "REQUIRED", message)));
    }
  }

  /** 不该传的字段传了也按 VALIDATION_FAILED 拦下（UNEXPECTED，照 Account.checkTerms 的先例）。 */
  private static void checkUnexpected(UUID value, String field, String message) {
    if (value != null) {
      throw new DomainException(
          GlobalErrorCode.VALIDATION_FAILED,
          message,
          List.of(new ErrorDetail(field, "UNEXPECTED", message)));
    }
  }
}
