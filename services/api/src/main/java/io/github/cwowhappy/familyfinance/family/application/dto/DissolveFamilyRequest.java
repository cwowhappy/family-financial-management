package io.github.cwowhappy.familyfinance.family.application.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 解散家庭的请求（FS-ACC-09 处理逻辑，设计 2.1 节）：正文是输入的家庭名称，用来确认是不可恢复的操作。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节）：没有名称是 422 {@code VALIDATION_FAILED}、 明细 {@code name}/{@code
 * NOT_BLANK}（FAM-I39 的第三段）。名称去掉首尾空白后和家庭名称不一样是 {@code ACC_DISSOLVE_NAME_MISMATCH}——
 * 去空白在应用服务里做（FAM-I39 的第一段：多一个空格也算对），成员（不是管理员）调是 403。
 *
 * @param name 输入的家庭名称（去首尾空白后要比对）
 */
public record DissolveFamilyRequest(@NotBlank(message = "家庭名称不能为空") String name) {}
