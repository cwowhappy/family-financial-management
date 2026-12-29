package io.github.cwowhappy.familyfinance.currency.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

/**
 * 币种：ISO 4217 的法定货币字典（V0005 建的 {@code currencies} 表，数据模型 3.10 节）。
 *
 * <p>F-005 起（设计 1.2.1 节，决策 11）字典有 31 行（迁移 V0017 预置，人民币是 V0005 的既有行）， 本模块还带着汇率聚合（{@link
 * ExchangeRate}）。这里仍然是只读的映射，参考数据由迁移预置，没有保存的入口： 按代码取币种的小数位（FS-TXN-01 输入字段“金额”，决策 12 的口径不变）， {@code
 * numeric_code} 和 {@code symbol} 供币种清单的接口输出（设计 2.1 节）； 两个时间戳列没有接口要用，仍不映射。
 */
@Entity
@Table(name = "currencies")
public class Currency {

  /** 表的主键（参考行的标识是迁移里固定的值，代码里只认 code）。 */
  @Id private UUID id;

  /** ISO 4217 的三位大写代码，唯一（ux_currencies_code）：别的表引用币种时外键指向它。 */
  @Column(name = "code", length = 3, nullable = false)
  private String code;

  /**
   * ISO 4217 的数字码（V0005 的 numeric_code 列）：三位、可以带前导零（澳元是 {@code 036}）， 映射成 {@code String} 不当数字（F-005
   * 的补充说明）。
   */
  @Column(name = "numeric_code", length = 3, nullable = false)
  private String numericCode;

  /** 中文名，比如“人民币”。 */
  @Column(name = "name", length = 50, nullable = false)
  private String name;

  /** 金额允许的小数位（0 到 4，数据库规范由 ck_currencies_decimals 兜底）：日元是 0，人民币是 2。 */
  @Column(name = "decimals", nullable = false)
  private int decimals;

  /** 币种符号（V0005 的 symbol 列），可空：人民币是 ¥，美元是 $。 */
  @Column(name = "symbol", length = 10)
  private String symbol;

  /** 给 JPA 用的构造，不对外。 */
  protected Currency() {}

  public String getCode() {
    return code;
  }

  /** ISO 4217 的数字码，三位、可以带前导零（澳元是 036）。 */
  public String getNumericCode() {
    return numericCode;
  }

  public String getName() {
    return name;
  }

  public int getDecimals() {
    return decimals;
  }

  /** 币种符号，可空（个别币种没有惯用的符号）。 */
  public String getSymbol() {
    return symbol;
  }
}
