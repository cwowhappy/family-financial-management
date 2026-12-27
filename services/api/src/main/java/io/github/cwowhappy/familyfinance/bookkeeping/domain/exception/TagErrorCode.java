package io.github.cwowhappy.familyfinance.bookkeeping.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;

/**
 * bookkeeping 模块标签业务规则的错误码，一律 422（接口设计第 5 章）。
 *
 * <p>取值和给人看的说明见技术设计 2.4 节（接口的错误码表），每条对应规格里的一处“异常与边界”。 同一个码下的几种情形靠消息区分（决策 11）。分类的错误码在 {@code
 * CategoryErrorCode}。
 */
public enum TagErrorCode implements ErrorCode {
  /** 账本里已经有同名的标签（FS-SET-02 处理逻辑第 8 步；验收 27）。 */
  TAG_NAME_DUPLICATE("TAG_NAME_DUPLICATE"),

  /** 一个账本已经有 50 个标签，不能再新增（FS-SET-02 处理逻辑第 8 步；验收 29）。 */
  TAG_LIMIT_EXCEEDED("TAG_LIMIT_EXCEEDED");

  private final String code;

  TagErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
