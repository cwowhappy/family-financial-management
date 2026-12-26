package io.github.cwowhappy.familyfinance.shared.api;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 健康检查的响应。
 *
 * <p>每个字段都标了必填：三个字段是控制器写死的常量，实际一定出现， 契约里不标的话前端生成的类型是可选的。
 */
record HealthResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String status,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String service,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String version) {}
