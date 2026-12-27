package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * 新建分类的请求（FS-TXN-02 输入字段，设计 2.1 节）。父分类、图标、两个标记可空——两个标记不传是假（CAT-I27 的缺省否）， 和 F-002 请求对象的可选字段一样用包装类型：
 * 这个版本（Jackson 3）的反序列化默认拒绝“缺了的基本类型字段”（FAIL_ON_NULL_FOR_PRIMITIVES）， 基本类型的布尔不传会被当成 400，到不了缺省值那一步。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字，CAT-I23、I24）； 名称的长度和“支出分类不能带被动收入标记”在聚合里再断言一遍（设计 1.6 节）。
 * 重名、父分类能不能挂由应用服务核对（设计 1.2 节）。
 *
 * @param type 类型（收入、支出）
 * @param name 名称，1 到 10 个字，同一父分类、同一类型下不重名
 * @param parentId 父分类，不传是一级分类；要在这个账本里、类型一致、挂上去不超过三级
 * @param icon 图标（预置图标集里的键），可空
 * @param passiveIncome 是否标记为被动收入，不传是假；只有收入分类能带
 * @param principalFlow 是否标记为本金往来，不传是假
 */
public record CreateCategoryRequest(
    @NotNull(message = "类型不能为空") CategoryType type,
    @NotBlank(message = "名称不能为空") @Size(max = 10, message = "名称最多 10 个字") String name,
    UUID parentId,
    @Size(max = 64, message = "图标最多 64 个字符") String icon,
    Boolean passiveIncome,
    Boolean principalFlow) {

  /** 标记缺省是假（设计 2.1 节的请求示例），应用服务从这里取。 */
  public boolean passiveIncomeOrDefault() {
    return Boolean.TRUE.equals(passiveIncome);
  }

  /** 同 {@link #passiveIncomeOrDefault}。 */
  public boolean principalFlowOrDefault() {
    return Boolean.TRUE.equals(principalFlow);
  }
}
