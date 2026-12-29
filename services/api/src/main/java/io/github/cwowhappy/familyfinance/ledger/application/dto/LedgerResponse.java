package io.github.cwowhappy.familyfinance.ledger.application.dto;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerStatus;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 账本（设计 2.4 节的账本项）：账本列表和账本详情接口的响应。 接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来交给 Controller。
 *
 * <p>每个字段都标了必填：它们实际一定出现（列都是 NOT NULL，启用的币种经 copyOf 转成列表）， 契约里不标的话前端生成的类型全是可选的。
 *
 * @param id 账本的标识
 * @param name 名称
 * @param type 类型（个人、家庭、示例）
 * @param icon 图标（预置图标集里的键）
 * @param baseCurrency 本位币（ISO 4217 的代码）
 * @param enabledCurrencies 启用的币种的代码
 * @param status 状态（正常、已删除）
 * @param createdAt 创建的时刻
 * @param familyId 归属的家庭，个人账本为空（设计 2.4 节）
 */
public record LedgerResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LedgerType type,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String icon,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String baseCurrency,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> enabledCurrencies,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) LedgerStatus status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) UUID familyId) {

  /**
   * 从聚合抄出字段。启用的币种按代码字典序输出（F-005 设计 2.5 节钉死的排序，原来是聚合集合的插入序）； 聚合自己的 {@code getEnabledCurrencies()}
   * 仍是聚合集合的次序，不受这里影响。
   */
  public static LedgerResponse of(Ledger ledger) {
    return new LedgerResponse(
        ledger.getId(),
        ledger.getName(),
        ledger.getType(),
        ledger.getIcon(),
        ledger.getBaseCurrency(),
        ledger.getEnabledCurrencies().stream().sorted().toList(),
        ledger.getStatus(),
        ledger.getCreatedAt(),
        ledger.getFamilyId().orElse(null));
  }
}
