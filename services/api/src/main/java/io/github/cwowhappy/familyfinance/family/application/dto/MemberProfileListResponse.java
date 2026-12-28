package io.github.cwowhappy.familyfinance.family.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * 成员档案的列表（设计 2.3 节）：状态正常的在前、已归档的在后，各自按创建时间、标识（顺序由仓储定，照 {@code TagService} 的说法）。
 *
 * @param items 档案，按上面的次序排好
 */
public record MemberProfileListResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<MemberProfileResponse> items) {}
