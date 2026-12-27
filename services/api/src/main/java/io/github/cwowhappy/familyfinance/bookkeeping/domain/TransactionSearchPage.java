package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * 流水查找的一页（FS-TXN-05；F-003 设计 1.4 节）：按交易日期倒序、记账时间倒序、标识倒序排好的一页， 和按同一组条件算出的总数和收支合计。排序和翻页照 {@link
 * TransactionRepository#search} 的约定（页码从 0 起）。
 *
 * <p>合计是全部符合条件的结果（不是当前页）的本位币金额（决策 02），转账不计；没有符合条件的行时两个合计是 0.00（两位小数）。
 *
 * @param items 这一页的交易
 * @param total 符合条件的总笔数
 * @param incomeTotal 收入合计（两位小数）
 * @param expenseTotal 支出合计（两位小数）
 */
public record TransactionSearchPage(
    List<Transaction> items, long total, BigDecimal incomeTotal, BigDecimal expenseTotal) {

  public TransactionSearchPage {
    Objects.requireNonNull(items, "流水查找的一页不能为空");
    Objects.requireNonNull(incomeTotal, "收入合计不能为空");
    Objects.requireNonNull(expenseTotal, "支出合计不能为空");
    items = List.copyOf(items);
  }
}
