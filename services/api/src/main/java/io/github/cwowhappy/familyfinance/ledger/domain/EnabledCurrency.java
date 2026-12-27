package io.github.cwowhappy.familyfinance.ledger.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * 账本启用的币种（设计 3.2 节的 {@code ledger_currencies}）：账本聚合的从表，随账本一起创建和保存， 不单独记创建人（数据模型 3.7 节）。外键 {@code
 * ledger_id} 由它自己持有，归属账本在 {@link #attachTo} 里接上。
 *
 * <p>只在聚合内部构造和修改，聚合外通过 {@link Ledger#getEnabledCurrencies()} 读币种的代码。时间由聚合传入， 不经过回调取（设计 1.2
 * 节）；从表行不单独改，两个时间戳只在接入时写下。
 */
@Entity
@Table(name = "ledger_currencies")
public class EnabledCurrency {

  @Id private UUID id;

  /** 归属的账本（外键 ledger_id，设计 3.2 节）。 */
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "ledger_id", nullable = false)
  private Ledger ledger;

  /** 币种的代码，外键到 currencies.code（设计 3.2 节）。 */
  @Column(name = "currency_code", length = 3, nullable = false)
  private String currencyCode;

  private Instant createdAt;

  private Instant updatedAt;

  /** 给 JPA 用的构造，不对外。 */
  protected EnabledCurrency() {}

  /** 启用一个币种：标识由应用生成（决策 13）。归属的账本由聚合在 {@link #attachTo} 里接上。 */
  EnabledCurrency(UUID id, String currencyCode) {
    this.id = Objects.requireNonNull(id, "标识不能为空");
    this.currencyCode = Objects.requireNonNull(currencyCode, "币种的代码不能为空");
  }

  /** 接进聚合：归属的账本和创建的时刻一起定下来，创建时间和修改时间都取它。账本的工厂调用。 */
  void attachTo(Ledger ledger, Instant now) {
    this.ledger = Objects.requireNonNull(ledger, "归属的账本不能为空");
    Objects.requireNonNull(now, "创建的时刻不能为空");
    this.createdAt = now;
    this.updatedAt = now;
  }

  /** 币种的代码。包内可见：聚合用它核对不变量、对外给代码的集合。 */
  String getCurrencyCode() {
    return currencyCode;
  }

  /** 创建的时刻。包内可见：聚合的从表不对外，测试断言用。 */
  Instant getCreatedAt() {
    return createdAt;
  }

  /** 修改的时刻。包内可见：聚合的从表不对外，测试断言用。 */
  Instant getUpdatedAt() {
    return updatedAt;
  }
}
