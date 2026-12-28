package io.github.cwowhappy.familyfinance.family.application.dto;

import io.github.cwowhappy.familyfinance.family.domain.Relationship;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 接受邀请时新建档案的请求（设计 2.2 节的 {@code newProfile}）：成员档案的约束和 {@link MemberProfileRequest}
 * 相同，只是加入时用不到出生日期。接受邀请的接口在 F-004 的 Task 8 接端点，这里先把对象建好。
 *
 * @param name 姓名，去掉首尾空白后 1 到 20 个字
 * @param relationship 和本人的关系，不传缺省“其他”
 */
public record NewMemberProfileRequest(
    @NotBlank(message = "姓名不能为空") @Size(max = 20, message = "姓名最多 20 个字") String name,
    Relationship relationship) {

  /** 关系缺省是“其他”（设计 2.3 节），应用服务从这里取。 */
  public Relationship relationshipOrDefault() {
    return relationship == null ? Relationship.OTHER : relationship;
  }
}
