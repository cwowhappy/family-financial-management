package io.github.cwowhappy.familyfinance.family.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改家庭的请求（FS-ACC-03 输入字段，设计 2.1 节）：整体替换名称和头像，和创建的约束一样。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字，FAM-I19）； 名称的长度和空白在聚合里再断言一遍（{@code Family.change}）。
 * 只有管理员能改（GR-05），由应用服务判角色。
 *
 * @param name 名称，去掉首尾空白后 2 到 20 个字
 * @param avatar 头像，预置图标集里的键，不选落缺省的 {@code default}，最多 64 个字符
 */
public record UpdateFamilyRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 20, message = "名称最多 20 个字") String name,
    @Size(max = 64, message = "头像最多 64 个字符") String avatar) {}
