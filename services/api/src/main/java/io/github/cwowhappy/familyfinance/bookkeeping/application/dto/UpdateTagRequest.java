package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 标签改名的请求（FS-SET-02 输入字段，设计 2.2 节）。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字，TAG-I06）； 名称的长度和空白在聚合里再断言一遍（设计 1.6 节）。
 * 重名（排除自己，TAG-I10）由应用服务核对（设计 1.3 节）；查重名之前应用服务先去掉名称的首尾空白。
 *
 * @param name 名称，去掉首尾空白后 1 到 20 个字，账本内不重名
 */
public record UpdateTagRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 20, message = "名称最多 20 个字") String name) {}
