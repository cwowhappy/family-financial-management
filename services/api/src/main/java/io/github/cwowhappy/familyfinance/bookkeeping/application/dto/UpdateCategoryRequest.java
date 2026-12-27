package io.github.cwowhappy.familyfinance.bookkeeping.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * 编辑分类的请求（FS-TXN-02 处理逻辑第 3 步，设计 2.1 节）：整体替换，没带的可选项等于清掉（CAT-I41 的提升为一级）； 类型不在请求里——类型不能改（设计 1.2
 * 节，聚合的 {@code change} 也不改类型）。已隐藏的也能编辑（验收 10）。 两个标记用包装类型（理由见 {@code
 * CreateCategoryRequest}）：不传是假（CAT-I45 的“不带 principalFlow，整体替换后是假”）。
 *
 * @param name 名称，1 到 10 个字，同一父分类、同一类型下不重名（排除自己）
 * @param parentId 父分类，不传是提升为一级；要在这个账本里、类型一致、挂上去不超过三级、不能是自己或自己的下级
 * @param icon 图标（预置图标集里的键），不传是清掉
 * @param passiveIncome 是否标记为被动收入，不传是假；只有收入分类能带
 * @param principalFlow 是否标记为本金往来，不传是假；变了之后应用服务重算名下交易的本金金额（设计 1.4 节）
 */
public record UpdateCategoryRequest(
    @NotBlank(message = "名称不能为空") @Size(max = 10, message = "名称最多 10 个字") String name,
    UUID parentId,
    @Size(max = 64, message = "图标最多 64 个字符") String icon,
    Boolean passiveIncome,
    Boolean principalFlow) {

  /** 标记缺省是假（整体替换：没带的等于清掉），应用服务从这里取。 */
  public boolean passiveIncomeOrDefault() {
    return Boolean.TRUE.equals(passiveIncome);
  }

  /** 同 {@link #passiveIncomeOrDefault}。 */
  public boolean principalFlowOrDefault() {
    return Boolean.TRUE.equals(principalFlow);
  }
}
