package io.github.cwowhappy.familyfinance.architecture.fixture.allowed.api;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import java.util.List;

/**
 * 放行名单上的用法：引用名单上的值对象（{@code TransactionFilter}）和接口上的取值枚举（{@code TransactionType}）， 不违反“接口层不碰领域模型”。
 * 只给 {@code ArchitectureRulesTest} 用，不是真的接口层类。
 */
public final class AllowedApiReferences {

  /** 名单上的值对象出现在字段上。 */
  public TransactionFilter filter;

  /** 取值枚举出现在方法的参数上（流水列表的 {@code type} 查询参数的形状）。 */
  public void list(List<TransactionType> type) {
    // 方法体为空：引用写在签名上就够了
  }
}
