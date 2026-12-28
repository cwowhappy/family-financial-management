package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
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

/**
 * 交易（设计 2.2 节）：交易接口的响应。接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来交给 Controller； 账户名和分类名一起带出来（列表和详情都要显示，前端不必再查）。
 *
 * <p>每个字段都标了必填：键实际一定出现（可空的另标 {@code nullable = true}，照 AccountResponse 的写法）。 转账的 {@code
 * categoryId}、{@code categoryName}、{@code principalAmount} 是 null；收入支出的 {@code toAccountId}、{@code
 * toAccountName} 是 null。
 *
 * @param id 交易的标识
 * @param ledgerId 归属的账本
 * @param type 交易的类型（收入、支出、转账）
 * @param amount 原币金额，币种取自资金账户
 * @param currency 币种（ISO 4217 的代码）
 * @param exchangeRate 汇率（本 feature 恒为 1）
 * @param baseAmount 本位币金额（GR-13）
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
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt) {

  /**
   * 从聚合抄出字段，账户名、分类名和成员档案的姓名按传入的映射找（应用服务一次取全再按标识找，设计 2.2 节）。 {@code isPrincipalFlow}
   * 取分类上的标记，交易自己的本金金额之外还要它（转账没有分类，是假）。
   *
   * @param transaction 聚合
   * @param accounts 这个账本里全部账户（含已归档），按标识索引
   * @param categories 这个账本里全部分类，按标识索引
   * @param memberProfileNames 交易引用的成员档案的姓名，按标识索引（家庭账本里由应用服务一次取齐； 个人账本的流水没有成员，给空映射）
   */
  public static TransactionResponse of(
      Transaction transaction,
      Map<UUID, Account> accounts,
      Map<UUID, Category> categories,
      Map<UUID, String> memberProfileNames) {
    UUID toAccountId = transaction.getToAccountId().orElse(null);
    UUID categoryId = transaction.getCategoryId().orElse(null);
    // 复合外键保证交易引用的账户和分类都在同一个账本里，映射里取不到是数据损坏，让它带说明地炸出来而不是静默给 null
    Category category = categoryId != null ? requireIn(categories, categoryId) : null;
    UUID memberProfileId = transaction.getMemberProfileId().orElse(null);
    return new TransactionResponse(
        transaction.getId(),
        transaction.getLedgerId(),
        transaction.getType(),
        transaction.getAmount().amount(),
        transaction.getAmount().currency(),
        transaction.getExchangeRate(),
        transaction.getBaseAmount(),
        transaction.getPrincipalAmount().orElse(null),
        transaction.getTransactionDate(),
        transaction.getAccountId(),
        requireIn(accounts, transaction.getAccountId()).getName(),
        toAccountId,
        toAccountId != null ? requireIn(accounts, toAccountId).getName() : null,
        categoryId,
        category != null ? category.getName() : null,
        category != null && category.isPrincipalFlow(),
        memberProfileId,
        memberProfileId != null ? memberProfileNames.get(memberProfileId) : null,
        transaction.getNote().orElse(null),
        transaction.getSource(),
        transaction.getCreatedAt(),
        transaction.getUpdatedAt());
  }

  /** 按标识取引用的账户或分类，取不到是数据损坏（复合外键本应保证在），带着说明失败。 */
  private static <T> T requireIn(Map<UUID, T> byId, UUID id) {
    return Objects.requireNonNull(byId.get(id), "交易引用的账户或分类不在账本里，数据损坏：" + id);
  }
}
