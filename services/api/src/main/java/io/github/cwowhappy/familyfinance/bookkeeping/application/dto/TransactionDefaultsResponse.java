package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * 记账的默认值（设计 2.2 节、决策 07）：记一笔表单的账户和分类的默认选项。 每一项从最近一笔同类交易推导（不含已删除的，按记账时间倒序）； 上次使用的账户现在不能用
 * （已归档、不再是现金账户）或还没有记录时，账户退到排序最前的正常现金账户，分类是 null； 没有可用的现金账户时账户也是 null。
 *
 * <p>三个类型各算各的。账户和分类都可能为 null（响应里带 null，类型里标可空）。 顶层的 {@code memberProfileId} 是当前用户在本账本里记一笔时
 * 默认的成员（F-004 设计 2.4 节）： 家庭账本里是本人绑定的档案，个人账本里是 null，三个类型共用。
 *
 * @param memberProfileId 默认的成员档案（家庭账本里是本人绑定的，个人账本里是 null）
 * @param expense 记支出的默认账户和分类
 * @param income 记收入的默认账户和分类
 * @param transfer 记转账的默认账户（转账没有分类）
 */
public record TransactionDefaultsResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID memberProfileId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) CategoryDefaults expense,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) CategoryDefaults income,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) TransferDefaults transfer) {

  /**
   * 收入、支出的默认项：账户和分类都可能为 null（没有记录也没有可用的账户时； 上次使用的分类已经不在了而账户还能用时，账户照旧、分类是 null）。
   *
   * @param accountId 默认的资金账户
   * @param categoryId 默认的分类
   */
  public record CategoryDefaults(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID accountId,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID categoryId) {}

  /**
   * 转账的默认项：只有转出账户。
   *
   * @param accountId 默认的转出账户
   */
  public record TransferDefaults(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID accountId) {}
}
