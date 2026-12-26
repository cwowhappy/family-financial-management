package io.github.cwowhappy.familyfinance.bookkeeping.domain;

/**
 * 预置分类的种子行：复制进账本时需要的几个字段，不含标识和时间（种子的标识只属于种子表自己， 复制出的分类用应用新生成的标识，决策 13）。
 *
 * @param type 分类的类型
 * @param name 分类的名称
 * @param passiveIncome 是否标记为被动收入
 * @param principalFlow 是否标记为本金往来
 * @param sortOrder 在同一类型里的排序，从 1 起
 */
public record CategoryTemplateView(
    CategoryType type, String name, boolean passiveIncome, boolean principalFlow, int sortOrder) {}
