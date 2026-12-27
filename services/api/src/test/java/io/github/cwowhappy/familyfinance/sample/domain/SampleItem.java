package io.github.cwowhappy.familyfinance.sample.domain;

import io.github.cwowhappy.familyfinance.sample.domain.exception.SampleItemAlreadyArchivedException;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.UuidGenerator;

/**
 * 测试样例：一个按 DDD 写的聚合根，用来验证迁移、JPA 的映射和仓储这条链路，也作为以后写聚合的参照。
 *
 * <p>只在测试里用，不是业务代码。
 *
 * <p>时间由调用方传入：构造方法和修改方法都带 {@code now}，创建时间和修改时间从它取；聚合里不存时钟，也不在
 * {@code @PrePersist}、{@code @PreUpdate}、{@code @PostLoad} 里取时间（F-002 起的写法）。应用里的时钟在 {@code
 * config/DomainConfig} 里截断到微秒再注入，调用方取 {@code Instant.now(clock)}；截断到微秒的原因见那里。 业务聚合还要在构造时生成标识、用
 * {@code @PrePersist}、{@code @PostLoad} 补“已保存”的标记，完整的例子看 {@code bookkeeping/domain/Account}。
 */
@Entity
@Table(name = "sample_items")
public class SampleItem {

  /** 主键：UUIDv7。这个测试样例图省事，仍由 Hibernate 在保存时生成；业务聚合按数据模型 3.5 节在构造时由应用赋值（决策 13）。 */
  @Id
  @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
  private UUID id;

  private String name;

  @Enumerated(EnumType.STRING)
  private SampleItemStatus status;

  private Instant createdAt;

  private Instant updatedAt;

  /** 给 JPA 用的构造，不对外。 */
  protected SampleItem() {}

  /**
   * 新建一个状态正常的样例。
   *
   * @param name 名称，不能是空白
   * @param now 当前时间，创建时间和修改时间都取它
   */
  public SampleItem(String name, Instant now) {
    if (name == null || name.isBlank()) {
      throw new IllegalArgumentException("名称不能为空");
    }
    this.name = name;
    this.status = SampleItemStatus.ACTIVE;
    this.createdAt = Objects.requireNonNull(now, "当前时间不能为空");
    this.updatedAt = createdAt;
  }

  /**
   * 归档。已经归档的不能再归档，这条不变量由聚合根自己维护。
   *
   * @param now 当前时间，修改时间取它
   */
  public void archive(Instant now) {
    if (status == SampleItemStatus.ARCHIVED) {
      throw new SampleItemAlreadyArchivedException(id);
    }
    status = SampleItemStatus.ARCHIVED;
    updatedAt = Objects.requireNonNull(now, "当前时间不能为空");
  }

  public UUID getId() {
    return id;
  }

  public String getName() {
    return name;
  }

  public SampleItemStatus getStatus() {
    return status;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }
}
