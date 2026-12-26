package io.github.cwowhappy.familyfinance.ledger.application.dto;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 账本（设计 2.2 节的账本项）：账本列表和账本详情接口的响应。 接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来交给 Controller。
 *
 * @param id 账本的标识
 * @param name 名称
 * @param type 类型（个人、家庭、示例）
 * @param icon 图标（预置图标集里的键）
 * @param baseCurrency 本位币（ISO 4217 的代码）
 * @param enabledCurrencies 启用的币种的代码
 * @param status 状态（正常、已删除）
 * @param createdAt 创建的时刻
 */
public record LedgerResponse(
    UUID id,
    String name,
    LedgerType type,
    String icon,
    String baseCurrency,
    List<String> enabledCurrencies,
    LedgerStatus status,
    Instant createdAt) {

  /** 从聚合抄出字段。启用的币种是聚合给的只读副本，这里转成列表。 */
  public static LedgerResponse of(Ledger ledger) {
    return new LedgerResponse(
        ledger.getId(),
        ledger.getName(),
        ledger.getType(),
        ledger.getIcon(),
        ledger.getBaseCurrency(),
        List.copyOf(ledger.getEnabledCurrencies()),
        ledger.getStatus(),
        ledger.getCreatedAt());
  }
}
