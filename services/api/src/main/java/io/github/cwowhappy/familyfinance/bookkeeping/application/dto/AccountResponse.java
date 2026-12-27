package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountCategory;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionSums;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.service.AccountBalanceDomainService;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * 账户（设计 2.1 节）：账户接口的响应。接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来交给 Controller； 余额和欠款由 {@code
 * AccountBalanceDomainService} 照 BR-06、BR-07 从交易的合计算出（决策 02）。
 *
 * <p>每个字段都标了必填：键实际一定出现（可空的另标 {@code nullable = true}，照 SessionResponse 的写法），
 * 契约里不标的话前端生成的类型全是可选的。信用卡的条款和欠款的三个字段只在信用卡上有， 其余账户上是 null；{@code balance} 只在现金账户上有，信用卡是
 * null（ACT-I06、I13）。
 *
 * @param id 账户的标识
 * @param ledgerId 归属的账本
 * @param name 名称
 * @param type 类型
 * @param category 类别（现金账户、信用账户），由类型决定
 * @param currency 币种（ISO 4217 的代码）
 * @param icon 图标（预置图标集里的键）
 * @param openingBalance 期初余额（信用卡是期初欠款），可以为负
 * @param openingDate 期初日期
 * @param creditLimit 信用卡的额度，其余账户为 null
 * @param statementDay 信用卡的账单日，其余账户为 null
 * @param dueDay 信用卡的还款日，其余账户为 null
 * @param minPaymentRatio 信用卡的最低还款额比例，其余账户为 null
 * @param status 状态（正常、已归档）
 * @param sortOrder 排序
 * @param hasTransactions 有没有交易（决定编辑时能不能改类型和币种，ACT-R01、ACT-R02）
 * @param balance 现金账户的余额（BR-06），信用卡为 null；可以为负
 * @param outstanding 信用卡的欠款（BR-07），其余账户为 null；多缴时为负
 * @param usedCredit 信用卡的已用额度（等于欠款，最低为 0），其余账户为 null
 * @param availableCredit 信用卡的可用额度（额度 − 欠款，负数表示超限），其余账户为 null
 * @param createdAt 创建的时刻
 * @param updatedAt 最后修改的时刻
 */
public record AccountResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID ledgerId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AccountType type,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AccountCategory category,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String currency,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String icon,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) BigDecimal openingBalance,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LocalDate openingDate,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) BigDecimal creditLimit,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) Integer statementDay,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) Integer dueDay,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true)
        BigDecimal minPaymentRatio,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) AccountStatus status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int sortOrder,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean hasTransactions,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) BigDecimal balance,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) BigDecimal outstanding,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) BigDecimal usedCredit,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true)
        BigDecimal availableCredit,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant updatedAt) {

  /**
   * 从聚合抄出字段，余额和欠款按类别算：现金账户算余额（BR-06），信用卡算欠款和额度（BR-07、FS-ACT-03）。
   *
   * @param account 聚合
   * @param hasTransactions 这个账户上有没有交易（应用服务查的）
   * @param sums 这个账户上四类交易的合计（不含已删除的）
   * @param balances 余额的领域服务
   */
  public static AccountResponse of(
      Account account,
      boolean hasTransactions,
      TransactionSums sums,
      AccountBalanceDomainService balances) {
    BigDecimal balance = null;
    BigDecimal outstanding = null;
    BigDecimal usedCredit = null;
    BigDecimal availableCredit = null;
    BigDecimal creditLimit = null;
    Integer statementDay = null;
    Integer dueDay = null;
    BigDecimal minPaymentRatio = null;
    if (account.isCash()) {
      balance = balances.cashBalance(account, sums);
    } else {
      CreditTerms terms = account.getCreditTerms().orElseThrow();
      outstanding = balances.outstanding(account, sums);
      usedCredit = balances.usedCredit(terms, outstanding);
      availableCredit = balances.availableCredit(terms, outstanding);
      creditLimit = terms.creditLimit();
      statementDay = terms.statementDay();
      dueDay = terms.dueDay();
      minPaymentRatio = terms.minPaymentRatio();
    }
    return new AccountResponse(
        account.getId(),
        account.getLedgerId(),
        account.getName(),
        account.getType(),
        account.category(),
        account.getCurrencyCode(),
        account.getIcon(),
        account.getOpeningBalance().amount(),
        account.getOpeningDate(),
        creditLimit,
        statementDay,
        dueDay,
        minPaymentRatio,
        account.getStatus(),
        account.getSortOrder(),
        hasTransactions,
        balance,
        outstanding,
        usedCredit,
        availableCredit,
        account.getCreatedAt(),
        account.getUpdatedAt());
  }
}
