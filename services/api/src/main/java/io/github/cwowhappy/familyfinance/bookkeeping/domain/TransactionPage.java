package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.List;
import java.util.Objects;

/**
 * 流水列表的一页（接口设计 3.6）：按交易日期倒序、记账时间倒序、标识倒序排好的一页，和按同样条件（不含已删除、 带同样的账户筛选）算出的总数。
 *
 * <p>排序固定在查询里，翻页只负责第几页和每页几条（页码从 0 起）。
 */
public record TransactionPage(List<Transaction> items, long total) {

  public TransactionPage {
    Objects.requireNonNull(items, "流水的一页不能为空");
    items = List.copyOf(items);
  }
}
