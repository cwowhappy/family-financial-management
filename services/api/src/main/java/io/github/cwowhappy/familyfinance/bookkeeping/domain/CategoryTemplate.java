package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * 预置分类的种子表（设计 3.2 节的 {@code category_templates}）：功能规格总览 5.1 节的两张表，
 * 由迁移预置（V0007），创建账本时复制成账本的分类（BR-09）。
 *
 * <p>预置分类都是一级的，所以没有父分类。参考数据由迁移写入，应用只读，不写这张表。
 */
@Entity
@Table(name = "category_templates")
public class CategoryTemplate {

  @Id private UUID id;

  @Enumerated(EnumType.STRING)
  @Column(name = "type", nullable = false)
  private CategoryType type;

  @Column(name = "name", length = 10, nullable = false)
  private String name;

  @Column(name = "is_passive_income", nullable = false)
  private boolean passiveIncome;

  @Column(name = "is_principal_flow", nullable = false)
  private boolean principalFlow;

  /** 在同一类型里的排序，从 1 起（设计 3.2 节）。 */
  @Column(name = "sort_order", nullable = false)
  private int sortOrder;

  private Instant createdAt;

  private Instant updatedAt;

  /** 给 JPA 用的构造，不对外。 */
  protected CategoryTemplate() {}

  public UUID getId() {
    return id;
  }

  public CategoryType getType() {
    return type;
  }

  public String getName() {
    return name;
  }

  /** 是否标记为被动收入。 */
  public boolean isPassiveIncome() {
    return passiveIncome;
  }

  /** 是否标记为本金往来。 */
  public boolean isPrincipalFlow() {
    return principalFlow;
  }

  public int getSortOrder() {
    return sortOrder;
  }
}
