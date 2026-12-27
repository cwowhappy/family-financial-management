package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;

/**
 * bookkeeping 模块分类业务规则的错误码，一律 422（接口设计第 5 章）。
 *
 * <p>取值和给人看的说明见技术设计 2.4 节（接口的错误码表），每条对应规格里的一处“异常与边界”。 同一个码下的几种情形靠消息区分（决策 11）。标签的错误码在 {@code
 * TagErrorCode}。
 */
public enum CategoryErrorCode implements ErrorCode {
  /** 同一父分类下已经有同名的分类，不分状态（隐藏的分类仍占用名称，需求补充说明第 13 条）。 */
  CAT_NAME_DUPLICATE("CAT_NAME_DUPLICATE"),

  /** 挂到第三级分类下面，超过三级（FS-TXN-02 异常第 1 条）。 */
  CAT_DEPTH_EXCEEDED("CAT_DEPTH_EXCEEDED"),

  /** 父分类不在这个账本里，或者类型和本分类不一致（BR-08；TXN-R02）。 */
  CAT_PARENT_NOT_USABLE("CAT_PARENT_NOT_USABLE"),

  /** 父分类是本分类自己或它的下级（FS-TXN-02 异常第 2 条）。 */
  CAT_PARENT_CYCLE("CAT_PARENT_CYCLE"),

  /** 隐藏、合并时还有状态正常的下级；删除时还有任何状态的下级（验收 12、18、22）。 */
  CAT_HAS_CHILDREN("CAT_HAS_CHILDREN"),

  /** 取消隐藏时父分类还是已隐藏的（验收 14）。 */
  CAT_PARENT_HIDDEN("CAT_PARENT_HIDDEN"),

  /** 合并的目标不在这个账本里、已隐藏、类型不一致，或者是来源自己和它的下级（验收 16）。 */
  CAT_MERGE_TARGET_INVALID("CAT_MERGE_TARGET_INVALID"),

  /** 删除预置分类（验收 20）。 */
  CAT_PRESET("CAT_PRESET"),

  /** 删除有交易的分类，含已删除未清除的（验收 21）。 */
  CAT_HAS_TRANSACTIONS("CAT_HAS_TRANSACTIONS");

  private final String code;

  CategoryErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
