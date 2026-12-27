package io.github.cwowhappy.familyfinance.currency.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * 币种：ISO 4217 的法定货币字典（V0005 建的 {@code currencies} 表，数据模型 3.10 节）。
 *
 * <p>这个模块这次只有只读的查询（设计 1.1 节，决策 12）：按代码取币种的小数位， 记账时金额的小数位不超过它（FS-TXN-01 输入字段“金额”）。
 * 参考数据由迁移预置（V0005），没有保存的入口；表的其余列（{@code numeric_code}、{@code symbol}、 两个时间戳）这次不映射，需要的字段随 F-005 再加。
 */
@Entity
@Table(name = "currencies")
public class Currency {

  /** 表的主键（参考行的标识是迁移里固定的值，代码里只认 code）。 */
  @Id private UUID id;

  /** ISO 4217 的三位大写代码，唯一（ux_currencies_code）：别的表引用币种时外键指向它。 */
  @Column(name = "code", length = 3, nullable = false)
  private String code;

  /** 中文名，比如“人民币”。 */
  @Column(name = "name", length = 50, nullable = false)
  private String name;

  /** 金额允许的小数位（0 到 4，数据库规范由 ck_currencies_decimals 兜底）：日元是 0，人民币是 2。 */
  @Column(name = "decimals", nullable = false)
  private int decimals;

  /** 给 JPA 用的构造，不对外。 */
  protected Currency() {}

  public String getCode() {
    return code;
  }

  public String getName() {
    return name;
  }

  public int getDecimals() {
    return decimals;
  }
}
