package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * 合并分类的请求（FS-TXN-02 处理逻辑第 5 步，设计 2.1 节）：只有一个目标。 目标要和来源同类型、状态正常、不是来源自己或它的下级、在这个账本里， 由应用服务核对
 * （CAT_MERGE_TARGET_INVALID，设计 2.4 节）。
 *
 * @param targetId 合并的目标：来源名下的流水都会改归它，来源变为已隐藏
 */
public record MergeCategoryRequest(@NotNull(message = "目标不能为空") UUID targetId) {}
