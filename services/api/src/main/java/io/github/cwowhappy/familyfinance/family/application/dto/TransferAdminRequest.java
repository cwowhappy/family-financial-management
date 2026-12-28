package io.github.cwowhappy.familyfinance.family.application.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * 转让管理员的请求（FS-ACC-05 处理逻辑，设计 2.1 节）。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字）：没有标识是 422 {@code VALIDATION_FAILED}、 明细 {@code
 * membershipId}。接任的目标不是本家庭里状态正常的成员关系是 404、成员（不是管理员）调是 403， 由应用服务判（设计 2.7 节）；聚合里 {@code
 * Family.transferAdmin} 再断言一遍。
 *
 * @param membershipId 接任的成员关系的标识（必须是本家庭里状态正常的成员关系）
 */
public record TransferAdminRequest(@NotNull(message = "接任成员的标识必须提供") UUID membershipId) {}
