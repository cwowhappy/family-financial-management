package io.github.cwowhappy.familyfinance.family.domain.exception;

import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorCode;

/**
 * family 模块家庭业务规则的错误码，一律 422（接口设计第 5 章）。取值用 {@code ACC_} 开头（决策 18：家庭在功能规格的模块 01， 模块码照接口设计 5.3
 * 节，不加新的模块码）。
 *
 * <p>取值和给人看的说明见 F-004 技术设计 2.5 节，每条对应规格里的一处“异常与边界”。 同一个码下的几种情形靠消息区分（照 {@code TagErrorCode}
 * 的做法）。聚合里参数不合法的（名称的长度、出生日期晚于今天） 不用这里的码，由 {@code DomainException} 直接带 {@code VALIDATION_FAILED}
 * 和明细抛出。 {@code ACC_ALREADY_MEMBER} 不在 2.5 节的清单里，但它由设计 1.2 节的方法表和 2.2 节明确使用（同一个人在本家庭 再接受邀请），用例
 * FAM-U08 也按它断言，照方法表补在这里。
 */
public enum FamilyErrorCode implements ErrorCode {
  /** 已属于家庭时创建家庭，或者接受别的家庭的邀请（BR-01，需求 4、17）。 */
  ACC_ALREADY_IN_FAMILY("ACC_ALREADY_IN_FAMILY"),

  /** 已经是这个家庭里状态正常的成员，再接受这个家庭的邀请（设计 1.2 节的方法表、2.2 节；FAM-U08）。 */
  ACC_ALREADY_MEMBER("ACC_ALREADY_MEMBER"),

  /** 家庭已有 10 个成员时生成邀请、接受邀请（ACC-R01，需求 10、17）。 */
  ACC_MEMBER_LIMIT_EXCEEDED("ACC_MEMBER_LIMIT_EXCEEDED"),

  /** 邀请码不是 8 位或字符不对；邀请不存在、已过期、已失效、已使用（FS-ACC-04，需求 7、13）。 */
  ACC_INVITATION_INVALID("ACC_INVITATION_INVALID"),

  /** 成员调了只有管理员能做的操作（聚合里的断言；接口层先判角色时返回 403，这是第二道保险）（GR-05，需求 11）。 */
  ACC_ADMIN_REQUIRED("ACC_ADMIN_REQUIRED"),

  /** 操作人在这个家庭里没有状态正常的成员关系（接口层是 404，这是聚合的第二道保险）（设计 1.2 节）。 */
  ACC_NOT_A_MEMBER("ACC_NOT_A_MEMBER"),

  /** 管理员退出家庭（BR-04，需求 46）。 */
  ACC_ADMIN_CANNOT_LEAVE("ACC_ADMIN_CANNOT_LEAVE"),

  /** 移除管理员，包括管理员移除自己（BR-04，需求 48）。 */
  ACC_ADMIN_CANNOT_BE_REMOVED("ACC_ADMIN_CANNOT_BE_REMOVED"),

  /** 家庭只有一位成员时转让（FS-ACC-05，需求 21）。 */
  ACC_ADMIN_TRANSFER_LAST_MEMBER("ACC_ADMIN_TRANSFER_LAST_MEMBER"),

  /** 接任的不是本家庭里状态正常的成员（FS-ACC-05，需求 23）。 */
  ACC_ADMIN_TRANSFER_TARGET_INVALID("ACC_ADMIN_TRANSFER_TARGET_INVALID"),

  /** 家庭已有 20 个档案时新增，或者加入时新建（ACC-R01，需求 29）。 */
  ACC_PROFILE_LIMIT_EXCEEDED("ACC_PROFILE_LIMIT_EXCEEDED"),

  /** 要绑定的档案不是本家庭的、已经绑定、或者已归档（BR-03，需求 19）。 */
  ACC_PROFILE_NOT_BINDABLE("ACC_PROFILE_NOT_BINDABLE"),

  /** 归档一个绑定中的档案；删除一个绑定中的或者名下有交易的档案（BR-03、GR-19，需求 30、32）。 */
  ACC_PROFILE_IN_USE("ACC_PROFILE_IN_USE"),

  /** 解散时输入的家庭名称不对（FS-ACC-09，需求 56）。 */
  ACC_DISSOLVE_NAME_MISMATCH("ACC_DISSOLVE_NAME_MISMATCH");

  private final String code;

  FamilyErrorCode(String code) {
    this.code = code;
  }

  @Override
  public String code() {
    return code;
  }
}
