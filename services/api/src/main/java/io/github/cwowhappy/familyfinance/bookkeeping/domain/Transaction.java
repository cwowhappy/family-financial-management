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
 * ck_transactions_by_type} 兜底。 {@link #recordExchangeGainLoss} 建汇兑损益行（F-005 的决策
 * 06：跨币种转账的折算差额记成真实的收支流水）， 只有它写 {@code relatedTransactionId}。 本位币金额的算法按行的类型分支（设计 1.4.1
 * 节）：收入支出行有实扣金额时 {@code base_amount = settled_amount × (账户币种→本位币)}、没有时 {@code = amount ×
 * exchange_rate}；转账行两腿各算（转入腿进 {@code to_base_amount}）；折算的小数位由调用方按账本本位币的小数位传入（决策 09），一律 {@code
 * HALF_UP}。
 *
 * <p>F-005 起两类行的汇率列语义（设计 1.4.1 节末段）：转账行的 {@code exchange_rate} 仍是“本行金额的币种→本位币”， 表单上那条转出→转入的汇率在
 * {@code conversion_rate}；外币消费的 {@code exchange_rate} 是“原币→账户币种”（表单上那条）， {@code base_amount}
 * 是实扣折成本位币。汇率的来源（自动、手动）在 {@code exchange_rate_source}。
 * 分类带本金往来标记时本金金额等于金额（GR-10、BR-12）。归属的账本和引用的账户、分类只持标识，跨聚合的规则（账户和分类能不能用、金额的小数位、日期和期初）在 {@code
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

  /** 原币的币种，外键到 currencies.code（设计 3.2 节）。 */
  @Column(name = "currency_code", length = 3, nullable = false)
  private String currencyCode;

  /**
   * 汇率：1 单位本行的币种等于 exchange_rate 单位本位币。 收入支出行的语义随 F-005 分两种（设计 1.4.1 节）：同币种或账户币种不是原币时是折本位币的那条，
   * 外币消费是“原币→账户币种”（表单上那条）；转账行恒为“转出币种→本位币”。
   */
  @Column(name = "exchange_rate", nullable = false, precision = 24, scale = 10)
  private BigDecimal exchangeRate;

  /** 汇率的来源（需求 23）：自动或手动，见 {@link ExchangeRateSource}；列默认 AUTO。 */
  @Enumerated(EnumType.STRING)
  @Column(name = "exchange_rate_source", nullable = false)
  private ExchangeRateSource exchangeRateSource;

  /** 实际扣款金额（账户的币种，需求 23）：只有外币消费（交易的币种 ≠ 账户的币种）的收入支出有。 余额按它记账（设计 1.4.4 节的合计口径）。 */
  @Column(name = "settled_amount", precision = 19, scale = 4)
  private BigDecimal settledAmount;

  /** 本位币金额（需求 24）：按行的类型分支算（见类注释），小数位按账本本位币。 */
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

  /** 转入腿的币种，只有转账有（外键 to_currency_code，设计 3.2 节）。 */
  @Column(name = "to_currency_code", length = 3)
  private String toCurrencyCode;

  /** 转入金额（转入账户的币种，需求 32），只有转账有。 */
  @Column(name = "to_amount", precision = 19, scale = 4)
  private BigDecimal toAmount;

  /** 转入币种→本位币的汇率（写 {@code to_base_amount} 用的那条），只有转账有。 */
  @Column(name = "to_exchange_rate", precision = 24, scale = 10)
  private BigDecimal toExchangeRate;

  /** 转入腿的本位币金额（需求 32），只有转账有。 */
  @Column(name = "to_base_amount", precision = 19, scale = 2)
  private BigDecimal toBaseAmount;

  /** 转出币种→转入币种的汇率（表单上那条，需求 31），只有转账有。 */
  @Column(name = "conversion_rate", precision = 24, scale = 10)
  private BigDecimal conversionRate;

  /**
   * 引发汇兑损益的转账（复合外键 (related_transaction_id, ledger_id)，带 {@code ON DELETE CASCADE}——
   * 物理清除转账行时由数据库连带删掉损益行，设计 1.4.5 节写明的例外）。只有汇兑损益行有： {@code record}、{@code transfer} 建出来的行一律是空，{@code
   * change} 的参数表里没有它、改不了。
   */
  @Column(name = "related_transaction_id")
  private UUID relatedTransactionId;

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

  /** 来源（GR-22）：用户手工填写的是 MANUAL，汇兑损益行是 FX_GAIN_LOSS（决策 06），其余取值随各自的功能进来。 */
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
   * 记一笔收入或支出（FS-TXN-01 处理逻辑第 2、3、4 步）：金额大于 0，来源为手动； 分类带本金往来标记时本金金额等于金额，否则为空。 本位币金额按实扣分支算（见类注释）。
   * 转账不在这里，用 {@link #transfer}；汇兑损益行用 {@link #recordExchangeGainLoss}。
   *
   * <p>金额不是正数、日期缺字段、账户和分类缺字段抛 {@code VALIDATION_FAILED}（明细见设计 2.3 节的末段）； 传 {@link
   * TransactionType#TRANSFER} 是调用方的程序错误，抛 {@code IllegalArgumentException}。 {@code settledAmount} 和
   * {@code settledToBaseRate} 只给一个是调用方的程序错误，抛 {@code NullPointerException}。 引用的账户和分类能不能用、金额的小数位由
   * TransactionPolicyDomainService 核对（设计 1.3 节），这里不查。
   *
   * @param id 交易的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param type 交易的类型，收入或支出
   * @param amount 原币金额，大于 0；外币消费时币种是账本启用的原币、同币种时是账户的币种
   * @param exchangeRate 原币→账户币种的汇率（外币消费，表单上那条）或本行金额的币种→本位币的汇率，同币种时是 1
   * @param exchangeRateSource 汇率的来源：自动或手动
   * @param settledAmount 实际扣款金额（账户的币种），可空：外币消费的实扣，同币种的行传空
   * @param settledToBaseRate 账户币种→本位币的汇率：{@code settledAmount} 非空时必填，为空时必须也是空（应用服务取好传入）
   * @param baseCurrencyDecimals 账本本位币的小数位，本位币金额按它舍入（决策 09）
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
      ExchangeRateSource exchangeRateSource,
      Money settledAmount,
      BigDecimal settledToBaseRate,
      int baseCurrencyDecimals,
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
    Objects.requireNonNull(exchangeRateSource, "汇率的来源不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (type == TransactionType.TRANSFER) {
      throw new IllegalArgumentException("record 只用于收入和支出，转账用 transfer");
    }
    checkSettledPair(settledAmount, settledToBaseRate);
    checkAmount(amount);
    checkDate(transactionDate);
    checkRequired(accountId, "accountId", "资金账户必须提供");
    checkRequired(categoryId, "categoryId", "分类必须提供");
    Transaction transaction = new Transaction();
    transaction.id = id;
    transaction.ledgerId = ledgerId;
    transaction.type = type;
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
    transaction.principalAmount = categoryIsPrincipalFlow ? amount.amount() : null;
    applyLineAmounts(
        transaction,
        amount,
        exchangeRate,
        exchangeRateSource,
        settledAmount,
        settledToBaseRate,
        baseCurrencyDecimals);
    return transaction;
  }

  /**
   * 记一笔转账（FS-TXN-03 处理逻辑第 1、4 步）：转出和转入不能相同（{@code TXN_SAME_ACCOUNT}）， 没有分类、本金金额为空。两腿各带各的币种和汇率（F-005
   * 的决策 05）：转出腿的 {@code exchange_rate} 是“转出币种→本位币”， 转入腿的币种、金额、汇率各占一列，表单上那条转出→转入的汇率在 {@code
   * conversionRate}；同币种时 {@code toCurrency} 是账户的币种、 {@code toAmount} 等于金额、两条汇率都是 1。转账行不带实扣金额（{@code
   * ck_transactions_by_type} 兜底）。 收入和支出用 {@link #record}。
   *
   * <p>金额不是正数、日期或两个账户缺字段抛 {@code VALIDATION_FAILED}（明细见设计 2.3 节的末段）； 转入腿的四个值缺了任何一个是调用方的程序错误，抛
   * {@code NullPointerException}。 引用的两个账户能不能用、金额的小数位由 TransactionPolicyDomainService 核对（设计 1.3
   * 节），这里不查。
   *
   * @param id 交易的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param amount 转出金额，按转出账户的币种，大于 0
   * @param exchangeRate 转出币种→本位币的汇率，转出账户就是本位币时是 1
   * @param conversionRate 转出币种→转入币种的汇率（表单上那条）
   * @param exchangeRateSource 汇率的来源：自动或手动
   * @param toCurrency 转入腿的币种
   * @param toAmount 转入金额，按转入账户的币种，大于 0
   * @param toExchangeRate 转入币种→本位币的汇率
   * @param baseCurrencyDecimals 账本本位币的小数位，两条腿的本位币金额都按它舍入（决策 09）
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
      BigDecimal conversionRate,
      ExchangeRateSource exchangeRateSource,
      String toCurrency,
      Money toAmount,
      BigDecimal toExchangeRate,
      int baseCurrencyDecimals,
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
    Objects.requireNonNull(conversionRate, "转出→转入的汇率不能为空");
    Objects.requireNonNull(exchangeRateSource, "汇率的来源不能为空");
    Objects.requireNonNull(toCurrency, "转入腿的币种不能为空");
    Objects.requireNonNull(toAmount, "转入金额不能为空");
    Objects.requireNonNull(toExchangeRate, "转入币种→本位币的汇率不能为空");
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
    transaction.exchangeRateSource = exchangeRateSource;
    transaction.toCurrencyCode = toCurrency;
    transaction.toAmount = toAmount.amount();
    transaction.toExchangeRate = toExchangeRate;
    transaction.conversionRate = conversionRate;
    applyLineAmounts(
        transaction, amount, exchangeRate, exchangeRateSource, null, null, baseCurrencyDecimals);
    transaction.toBaseAmount =
        toAmount.multiply(toExchangeRate, baseCurrencyDecimals, RoundingMode.HALF_UP).amount();
    return transaction;
  }

  /**
   * 记一笔汇兑损益（F-005 的决策 06；设计 1.4.5 节）：跨币种转账的折算差额由系统生成——类型收入（收益）或支出（损失）， 币种是账本的本位币、汇率
   * 1、汇率的来源自动，分类传入（汇兑收益、汇兑损失）， {@code relatedTransactionId} 指向引发它的转账。 只有这个工厂写 {@code
   * relatedTransactionId}（{@link #record}、{@link #transfer} 建出来的行一律是空， {@code change}
   * 的参数表里没有它、改不了）。传 {@link TransactionType#TRANSFER} 是调用方的程序错误，抛 {@code NullPointerException}。
   *
   * @param id 交易的标识，由应用生成（决策 13）
   * @param ledgerId 归属的账本
   * @param type 交易的类型，收入（汇兑收益）或支出（汇兑损失）
   * @param amount 差额的绝对值，按账本的本位币，大于 0
   * @param transactionDate 交易日期，随引发它的转账
   * @param baseCurrencyDecimals 账本本位币的小数位，本位币金额按它舍入
   * @param categoryId 分类（汇兑收益或汇兑损失）
   * @param accountId 挂的账户：引发它的转账的转入账户
   * @param relatedTransactionId 引发它的转账行的标识
   * @param memberProfileId 成员档案：原样保存、不判空，由调用方按账本的类型传
   * @param now 记账的时刻，记账时间和修改时间都取它
   */
  public static Transaction recordExchangeGainLoss(
      UUID id,
      UUID ledgerId,
      TransactionType type,
      Money amount,
      LocalDate transactionDate,
      int baseCurrencyDecimals,
      UUID categoryId,
      UUID accountId,
      UUID relatedTransactionId,
      UUID memberProfileId,
      Instant now) {
    Objects.requireNonNull(id, "标识不能为空");
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(amount, "金额不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (type != TransactionType.INCOME && type != TransactionType.EXPENSE) {
      throw new NullPointerException("汇兑损益行只能是收入或支出");
    }
    checkAmount(amount);
    Transaction transaction = new Transaction();
    transaction.id = id;
    transaction.ledgerId = ledgerId;
    transaction.type = type;
    transaction.transactionDate = transactionDate;
    transaction.categoryId = categoryId;
    transaction.accountId = accountId;
    transaction.toAccountId = null;
    transaction.memberProfileId = memberProfileId;
    transaction.note = null;
    transaction.source = TransactionSource.FX_GAIN_LOSS;
    transaction.createdBy = null;
    transaction.createdAt = now;
    transaction.updatedAt = now;
    transaction.principalAmount = null;
    transaction.relatedTransactionId = relatedTransactionId;
    transaction.amount = amount.amount();
    transaction.currencyCode = amount.currency();
    transaction.exchangeRate = BigDecimal.ONE;
    transaction.exchangeRateSource = ExchangeRateSource.AUTO;
    transaction.settledAmount = null;
    transaction.baseAmount =
        amount.multiply(BigDecimal.ONE, baseCurrencyDecimals, RoundingMode.HALF_UP).amount();
    return transaction;
  }

  /**
   * 编辑流水（FS-TXN-06 处理逻辑第 1、2 步；TXN-R03）：改金额、实扣、汇率和来源、账户（转账是两个账户）、分类、日期和备注， 类型不能改——传进来的 {@code type}
   * 和原来的不一样抛 {@code TXN_TYPE_IMMUTABLE}，对象不变； 本金金额按新分类的标记重算（FS-TXN-04 第 5 步），本位币金额按新值重算。 {@code
   * relatedTransactionId} 不在参数表里、改不了（只有汇兑损益工厂写它）。
   *
   * <p>编辑时接口的请求体带 {@code type}（设计 2.2 节：同新建，类型必须和原来一样）。缺必填项的明细和新建一致（设计 2.3 节的末段）；
   * 支出收入带了转入账户、转账带了分类，同样是 {@code VALIDATION_FAILED}（明细码 {@code UNEXPECTED}）；
   * 收入支出带了转账两腿的值、转账缺了两腿的值或带了实扣，是调用方的程序错误，抛 {@code NullPointerException}。 引用改动之后能不能用、金额的小数位由
   * TransactionPolicyDomainService.checkForChange 核对（设计 1.3 节），这里不查。
   * 已删除的交易不能再修改（聚合不变量的兜底；接口上对已删除的交易 {@code PUT} 是 404，由应用服务负责）。
   *
   * @param memberProfileId 成员档案（家庭账本里的流水记的成员，设计 1.5 节）：原样保存、不判空——必填与否由应用服务按账本的类型判（决策 07）， 个人账本的流水传空
   */
  public void change(
      TransactionType type,
      Money amount,
      BigDecimal exchangeRate,
      ExchangeRateSource exchangeRateSource,
      Money settledAmount,
      BigDecimal settledToBaseRate,
      int baseCurrencyDecimals,
      LocalDate transactionDate,
      UUID accountId,
      UUID toAccountId,
      String toCurrency,
      Money toAmount,
      BigDecimal toExchangeRate,
      BigDecimal conversionRate,
      UUID categoryId,
      boolean categoryIsPrincipalFlow,
      UUID memberProfileId,
      String note,
      Instant now) {
    Objects.requireNonNull(type, "交易类型不能为空");
    Objects.requireNonNull(amount, "金额不能为空");
    Objects.requireNonNull(exchangeRate, "汇率不能为空");
    Objects.requireNonNull(exchangeRateSource, "汇率的来源不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    if (isDeleted()) {
      throw new IllegalStateException("已删除的交易不能修改");
    }
    if (type != this.type) {
      throw new TransactionException(TransactionErrorCode.TXN_TYPE_IMMUTABLE, "交易的类型不能修改");
    }
    checkSettledPair(settledAmount, settledToBaseRate);
    checkAmount(amount);
    checkDate(transactionDate);
    checkRequired(accountId, "accountId", "资金账户必须提供");
    if (type == TransactionType.TRANSFER) {
      Objects.requireNonNull(toCurrency, "转入腿的币种不能为空");
      Objects.requireNonNull(toAmount, "转入金额不能为空");
      Objects.requireNonNull(toExchangeRate, "转入币种→本位币的汇率不能为空");
      Objects.requireNonNull(conversionRate, "转出→转入的汇率不能为空");
      if (settledAmount != null) {
        throw new NullPointerException("转账不能带实际扣款金额");
      }
      checkRequired(toAccountId, "toAccountId", "转入账户必须提供");
      checkUnexpected(categoryId, "categoryId", "转账没有分类");
      this.categoryId = null;
      this.toAccountId = toAccountId;
      this.toCurrencyCode = toCurrency;
      this.toAmount = toAmount.amount();
      this.toExchangeRate = toExchangeRate;
      this.toBaseAmount =
          toAmount.multiply(toExchangeRate, baseCurrencyDecimals, RoundingMode.HALF_UP).amount();
      this.conversionRate = conversionRate;
    } else {
      if (toCurrency != null
          || toAmount != null
          || toExchangeRate != null
          || conversionRate != null) {
        throw new NullPointerException("收入支出不能带转账转入腿的值");
      }
      checkRequired(categoryId, "categoryId", "分类必须提供");
      checkUnexpected(toAccountId, "toAccountId", "只有转账有转入账户");
      this.categoryId = categoryId;
      this.toAccountId = null;
      this.toCurrencyCode = null;
      this.toAmount = null;
      this.toExchangeRate = null;
      this.toBaseAmount = null;
      this.conversionRate = null;
    }
    this.principalAmount = categoryIsPrincipalFlow ? amount.amount() : null;
    this.transactionDate = transactionDate;
    this.accountId = accountId;
    this.memberProfileId = memberProfileId;
    this.note = note;
    this.updatedAt = now;
    applyLineAmounts(
        this,
        amount,
        exchangeRate,
        exchangeRateSource,
        settledAmount,
        settledToBaseRate,
        baseCurrencyDecimals);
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

  /** 汇率的来源（需求 23）：自动或手动。 */
  public ExchangeRateSource getExchangeRateSource() {
    return exchangeRateSource;
  }

  /** 实际扣款金额（账户的币种），空表示同币种的行、没有实扣。 */
  public Optional<BigDecimal> getSettledAmount() {
    return Optional.ofNullable(settledAmount);
  }

  /** 本位币金额（需求 24），本位币是账本的属性，需要币种时由调用方带上。 */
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

  /** 转入腿的币种，只有转账有。 */
  public Optional<String> getToCurrency() {
    return Optional.ofNullable(toCurrencyCode);
  }

  /** 转入金额（转入账户的币种），只有转账有。 */
  public Optional<BigDecimal> getToAmount() {
    return Optional.ofNullable(toAmount);
  }

  /** 转入币种→本位币的汇率，只有转账有。 */
  public Optional<BigDecimal> getToExchangeRate() {
    return Optional.ofNullable(toExchangeRate);
  }

  /** 转入腿的本位币金额，只有转账有。 */
  public Optional<BigDecimal> getToBaseAmount() {
    return Optional.ofNullable(toBaseAmount);
  }

  /** 转出币种→转入币种的汇率（表单上那条），只有转账有。 */
  public Optional<BigDecimal> getConversionRate() {
    return Optional.ofNullable(conversionRate);
  }

  /** 引发汇兑损益的转账，只有汇兑损益行有。 */
  public Optional<UUID> getRelatedTransactionId() {
    return Optional.ofNullable(relatedTransactionId);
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

  /**
   * 本行的金额、币种、汇率、来源、实扣和本位币金额一起保存（代码规范 2.2）： record、change 的收入支出行和 transfer
   * 的转出腿共用——“本行”对收入支出是原币、对转账是转出币种。 本位币金额的分支见 {@link #applyBaseAmount}。
   */
  private static void applyLineAmounts(
      Transaction transaction,
      Money amount,
      BigDecimal exchangeRate,
      ExchangeRateSource exchangeRateSource,
      Money settledAmount,
      BigDecimal settledToBaseRate,
      int baseCurrencyDecimals) {
    transaction.amount = amount.amount();
    transaction.currencyCode = amount.currency();
    transaction.exchangeRate = exchangeRate;
    transaction.exchangeRateSource = exchangeRateSource;
    transaction.settledAmount = settledAmount == null ? null : settledAmount.amount();
    applyBaseAmount(
        transaction, amount, exchangeRate, settledAmount, settledToBaseRate, baseCurrencyDecimals);
  }

  /**
   * 本位币金额的分支（设计 1.4.1 节；决策 09）：有实扣按实扣折本位币（{@code settledToBaseRate} 是账户币种→本位币的汇率， 由应用服务取好传入），没有按金额
   * × 汇率； 折算的小数位由调用方按本位币传入（{@code Money.multiply} 是唯一的折算路径），一律 {@code HALF_UP}。
   */
  private static void applyBaseAmount(
      Transaction transaction,
      Money amount,
      BigDecimal exchangeRate,
      Money settledAmount,
      BigDecimal settledToBaseRate,
      int baseCurrencyDecimals) {
    transaction.baseAmount =
        settledAmount != null
            ? settledAmount
                .multiply(settledToBaseRate, baseCurrencyDecimals, RoundingMode.HALF_UP)
                .amount()
            : amount.multiply(exchangeRate, baseCurrencyDecimals, RoundingMode.HALF_UP).amount();
  }

  /** 实扣金额和“实扣→本位币”的汇率必须同时给、同时不给——调用方的程序错误（设计 1.4.1 节）： 只给一头的话，本位币金额的分支不知道走哪条。 */
  private static void checkSettledPair(Money settledAmount, BigDecimal settledToBaseRate) {
    if (settledAmount != null && settledToBaseRate == null) {
      throw new NullPointerException("实扣金额非空时，“实扣→本位币”的汇率必须一起给");
    }
    if (settledAmount == null && settledToBaseRate != null) {
      throw new NullPointerException("实扣金额为空时，“实扣→本位币”的汇率也必须是空");
    }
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
