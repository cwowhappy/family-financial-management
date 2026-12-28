package io.github.cwowhappy.familyfinance.family.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建家庭的请求（FS-ACC-03 输入字段，设计 2.1 节）。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字，FAM-I07、I08）； 长度的最终判定在聚合里——名称去掉首尾空白后 2 到 20 个字的规则 {@code
 * Family.create} 已经断言过， 边缘的 {@code Size(max = 20)} 拦的是 21 个字及以上的，1 个字要进聚合才拦。 已属于家庭（BR-01）由应用服务核对（决策
 * 03）。
 *
 * @param name 名称，去掉首尾空白后 2 到 20 个字
 * @param avatar 头像，预置图标集里的键，不选落缺省的 {@code default}，最多 64 个字符
 */
public record CreateFamilyRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 20, message = "名称最多 20 个字") String name,
    @Size(max = 64, message = "头像最多 64 个字符") String avatar) {}
