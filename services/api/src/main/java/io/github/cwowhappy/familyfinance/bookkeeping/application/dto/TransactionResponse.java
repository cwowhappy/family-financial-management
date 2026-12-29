package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.ExchangeRateSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Transaction;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSource;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;

/**
 * 交易（设计 2.2 节；F-005 设计 2.4、2.5 节）：交易接口的响应。接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来交给 Controller；
 * 账户名和分类名一起带出来（列表和详情都要显示，前端不必再查）。
 *
 * <p>每个字段都标了必填：键实际一定出现（可空的另标 {@code nullable = true}，照 AccountResponse 的写法）。 转账的 {@code
 * categoryId}、{@code categoryName}、{@code principalAmount} 是 null；收入支出的 {@code toAccountId}、{@code
 * toAccountName} 是 null；外币消费之外 {@code settledAmount} 是 null； {@code feeTransactionId}
 * 只在记一笔的响应里有值（指向同一次代建的手续费行），详情和列表里恒为空。
 *
 * <p>金额的输出按币种的小数位在组装层统一（F-005 决策 10，设计 2.5 节）：{@code amount} 按交易的币种、 {@code settledAmount}
 * 按账户的币种、{@code baseAmount} 和 {@code principalAmount} 按账本本位币， 一律 {@code setScale(decimals,
 * HALF_UP)}——写入侧的校验保证值超不出小数位， 这里只是削掉列补的零；汇率字段削掉列补的尾零、普通记法（{@code 7.20} 输出 {@code "7.2"}； 削完标度小于 0
 * 就回到 0 位，防 {@code stripTrailingZeros} 的科学记法，如 {@code 100.00…0} 得 {@code 1E+2}）。
 *
 * @param id 交易的标识
 * @param ledgerId 归属的账本
 * @param type 交易的类型（收入、支出、转账）
 * @param amount 原币金额，按交易的币种
 * @param currency 币种（ISO 4217 的代码）
 * @param exchangeRate 汇率：外币消费是“原币→账户币种”（表单上那条），其余是“本行金额的币种→本位币”
 * @param baseAmount 本位币金额（GR-13；外币消费是实扣 × 账户币种→本位币）
 * @param settledAmount 实际扣款金额（账户的币种，需求 23）：只有外币消费的收入支出有，其余为 null
 * @param exchangeRateSource 汇率的来源（需求 23）：自动或手动
 * @param toCurrency 转入腿的币种（需求 32）：只有转账有，其余为 null
 * @param toAmount 转入金额（转入账户的币种，需求 32）：只有转账有，其余为 null
 * @param toExchangeRate 转入币种→本位币的汇率（写 {@code toBaseAmount} 用的那条）：只有转账有，其余为 null
 * @param toBaseAmount 转入腿的本位币金额（需求 32）：只有转账有，其余为 null
 * @param conversionRate 转出币种→转入币种的汇率（表单上那条，需求 31）：只有转账有，其余为 null
 * @param relatedTransactionId 引发汇兑损益的转账（需求 34）：只有损益行非空，其余为 null
 * @param principalAmount 本金金额（GR-10），不是本金往来时为 null
 * @param transactionDate 交易日期
 * @param accountId 资金账户：收入的收款账户、支出的付款账户、转账的转出账户
 * @param accountName 账户的名称
 * @param toAccountId 转入账户，只有转账有
 * @param toAccountName 转入账户的名称，只有转账有
 * @param categoryId 分类，转账没有
 * @param categoryName 分类的名称，转账没有
 * @param isPrincipalFlow 分类是否带本金往来标记（转账为假）
 * @param memberProfileId 成员档案（家庭账本里的流水记的成员，F-004 设计 2.4 节），个人账本的流水没有
 * @param memberProfileName 成员档案的姓名，个人账本的流水没有
 * @param note 备注，可空
 * @param source 来源（GR-22）
 * @param feeTransactionId 同一次代建的手续费行的标识：只在记一笔的响应里有值，详情和列表里恒为 null
 * @param createdAt 记账的时刻
 * @param updatedAt 最后修改的时刻
 */
public record TransactionResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID ledgerId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) TransactionType type,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal amount,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String currency,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal exchangeRate,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal baseAmount,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            description = "实际扣款金额（账户的币种）：只有外币消费的收入支出有")
        BigDecimal settledAmount,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) ExchangeRateSource exchangeRateSource,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            description = "转入腿的币种：只有转账有")
        String toCurrency,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            description = "转入金额（转入账户的币种）：只有转账有")
        BigDecimal toAmount,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            description = "转入币种→本位币的汇率：只有转账有")
        BigDecimal toExchangeRate,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            description = "转入腿的本位币金额：只有转账有")
        BigDecimal toBaseAmount,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            description = "转出币种→转入币种的汇率（表单上那条）：只有转账有")
        BigDecimal conversionRate,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            description = "引发汇兑损益的转账：只有损益行非空")
        UUID relatedTransactionId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true)
        BigDecimal principalAmount,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDate transactionDate,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID accountId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String accountName,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID toAccountId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String toAccountName,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID categoryId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String categoryName,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean isPrincipalFlow,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID memberProfileId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String memberProfileName,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String note,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) TransactionSource source,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            nullable = true,
            description = "同一次代建的手续费行的标识：只在记一笔的响应里有值，详情和列表里恒为空")
        UUID feeTransactionId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt) {

  /**
   * 从聚合抄出字段，账户名、分类名和成员档案的姓名按传入的映射找（应用服务一次取全再按标识找，设计 2.2 节）。 {@code isPrincipalFlow}
   * 取分类上的标记，交易自己的本金金额之外还要它（转账没有分类，是假）。
   *
   * <p>金额按币种的小数位输出（F-005 决策 10）：小数位由应用服务取好传入—— {@code decimalsOf} 按 交易币种、账户币种（从 {@code accounts}
   * 里那一笔的账户取）各查一次；本位币的小数位单独传。 记一笔、编辑、详情传 {@code currencies::decimalsOf}（每笔两三次查询可以接受），
   * 流水列表先一次读出字典拼成映射再传 {@code map::get}（每页几十条，不能每条调两三次）。
   *
   * @param transaction 聚合
   * @param accounts 这个账本里全部账户（含已归档），按标识索引
   * @param categories 这个账本里全部分类，按标识索引
   * @param memberProfileNames 交易引用的成员档案的姓名，按标识索引（家庭账本里由应用服务一次取齐； 个人账本的流水没有成员，给空映射）
   * @param decimalsOf 币种代码到允许的小数位（0 到 4，决策 12）
   * @param baseCurrencyDecimals 账本本位币允许的小数位
   */
  public static TransactionResponse of(
      Transaction transaction,
      Map<UUID, Account> accounts,
      Map<UUID, Category> categories,
      Map<UUID, String> memberProfileNames,
      Function<String, Integer> decimalsOf,
      int baseCurrencyDecimals) {
    UUID toAccountId = transaction.getToAccountId().orElse(null);
    UUID categoryId = transaction.getCategoryId().orElse(null);
    // 复合外键保证交易引用的账户和分类都在同一个账本里，映射里取不到是数据损坏，让它带说明地炸出来而不是静默给 null
    Category category = categoryId != null ? requireIn(categories, categoryId) : null;
    Account account = requireIn(accounts, transaction.getAccountId());
    UUID memberProfileId = transaction.getMemberProfileId().orElse(null);
    return new TransactionResponse(
        transaction.getId(),
        transaction.getLedgerId(),
        transaction.getType(),
        scaled(
            transaction.getAmount().amount(), decimalsOf.apply(transaction.getAmount().currency())),
        transaction.getAmount().currency(),
        plainRate(transaction.getExchangeRate()),
        scaled(transaction.getBaseAmount(), baseCurrencyDecimals),
        transaction
            .getSettledAmount()
            .map(value -> scaled(value, decimalsOf.apply(account.getCurrencyCode())))
            .orElse(null),
        transaction.getExchangeRateSource(),
        // 转账两腿的五列只有转账行非空（ck_transactions_by_type 兜底），收入支出和损益行都是空
        transaction.getToCurrency().orElse(null),
        transaction
            .getToAmount()
            .map(
                value -> scaled(value, decimalsOf.apply(transaction.getToCurrency().orElseThrow())))
            .orElse(null),
        transaction.getToExchangeRate().map(TransactionResponse::plainRate).orElse(null),
        transaction
            .getToBaseAmount()
            .map(value -> scaled(value, baseCurrencyDecimals))
            .orElse(null),
        transaction.getConversionRate().map(TransactionResponse::plainRate).orElse(null),
        transaction.getRelatedTransactionId().orElse(null),
        transaction
            .getPrincipalAmount()
            .map(value -> scaled(value, baseCurrencyDecimals))
            .orElse(null),
        transaction.getTransactionDate(),
        transaction.getAccountId(),
        account.getName(),
        toAccountId,
        toAccountId != null ? requireIn(accounts, toAccountId).getName() : null,
        categoryId,
        category != null ? category.getName() : null,
        category != null && category.isPrincipalFlow(),
        memberProfileId,
        memberProfileId != null ? memberProfileNames.get(memberProfileId) : null,
        transaction.getNote().orElse(null),
        transaction.getSource(),
        null,
        transaction.getCreatedAt(),
        transaction.getUpdatedAt());
  }

  /**
   * 记一笔的响应带上同一次代建的手续费行的标识（F-005 设计 2.4 节）：{@code of} 组装的其余字段原样保留， 只把 {@code feeTransactionId}
   * 换成传入的值；详情、列表和编辑的响应不调它（恒为空）。
   *
   * @param feeTransactionId 代建的手续费行的标识
   * @return 带着手续费行标识的副本
   */
  public TransactionResponse withFeeTransactionId(UUID feeTransactionId) {
    return new TransactionResponse(
        id,
        ledgerId,
        type,
        amount,
        currency,
        exchangeRate,
        baseAmount,
        settledAmount,
        exchangeRateSource,
        toCurrency,
        toAmount,
        toExchangeRate,
        toBaseAmount,
        conversionRate,
        relatedTransactionId,
        principalAmount,
        transactionDate,
        accountId,
        accountName,
        toAccountId,
        toAccountName,
        categoryId,
        categoryName,
        isPrincipalFlow,
        memberProfileId,
        memberProfileName,
        note,
        source,
        feeTransactionId,
        createdAt,
        updatedAt);
  }

  /** 按币种的小数位输出金额（组装层统一，F-005 决策 10）：一律 {@code setScale(decimals, HALF_UP)}。 */
  private static BigDecimal scaled(BigDecimal value, int decimals) {
    return value.setScale(decimals, java.math.RoundingMode.HALF_UP);
  }

  /**
   * 汇率的输出（设计 2.5 节）：削掉列补的尾零、普通记法（{@code 7.20} 输出 {@code "7.2"}）。 削完标度小于 0 就回到 0 位——{@code
   * stripTrailingZeros} 对 {@code 100.0000000000} 得 {@code 1E+2}（标度 −2）， 直接序列化会写成 {@code "1E+2"}。
   */
  private static BigDecimal plainRate(BigDecimal rate) {
    BigDecimal stripped = rate.stripTrailingZeros();
    return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
  }

  /** 按标识取引用的账户或分类，取不到是数据损坏（复合外键本应保证在），带着说明失败。 */
  private static <T> T requireIn(Map<UUID, T> byId, UUID id) {
    return Objects.requireNonNull(byId.get(id), "交易引用的账户或分类不在账本里，数据损坏：" + id);
  }
}
