package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.util.UUID;

/**
 * 预置分类的种子行：复制进账本时需要的几个字段，带标识（复制出的分类按它链接回种子行，F-005 决策 18）、 不带时间；复制出的分类自己的标识仍由应用新生成（决策 13）。
 *
 * @param id 预置行的固定标识（V0007 写死的值），复制时写进 {@code Category.templateId}（系统代建的行按它找回分类）
 * @param type 分类的类型
 * @param name 分类的名称
 * @param passiveIncome 是否标记为被动收入
 * @param principalFlow 是否标记为本金往来
 * @param sortOrder 在同一类型里的排序，从 1 起
 */
public record CategoryTemplateView(
    UUID id,
    CategoryType type,
    String name,
    boolean passiveIncome,
    boolean principalFlow,
    int sortOrder) {}
