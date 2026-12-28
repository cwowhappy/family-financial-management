package io.github.cwowhappy.familyfinance.family.application.dto;

import io.github.cwowhappy.familyfinance.family.domain.Relationship;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/**
 * 新增和修改成员档案的请求（FS-ACC-06 输入字段，设计 2.3 节）：两个接口共用一个对象，修改是整体替换—— 没带的字段按缺省值和空写回去（PROF-I09）。
 *
 * <p>格式类的校验在这里拦（接口设计 5.1 节：明细码用约束的名字，PROF-I06）： {@code Size(max = 20)} 拦的是 21 个字及以上的，1 个字要进聚合才拦。
 * 关系可空、缺省“其他”，出生日期可空——可空的引用类型直接用 {@code Relationship}、{@code LocalDate}（Jackson 3 对基本类型的字段遇到 {@code
 * null} 会 400，不能拆箱）。出生日期不晚于“今天”在聚合里判（{@code AFTER_TODAY}）， 边缘拦不到。
 *
 * @param name 姓名，去掉首尾空白后 1 到 20 个字
 * @param relationship 和本人的关系，不传缺省“其他”
 * @param birthDate 出生日期，可空，不晚于今天
 */
public record MemberProfileRequest(
    @NotBlank(message = "姓名不能为空") @Size(max = 20, message = "姓名最多 20 个字") String name,
    Relationship relationship,
    LocalDate birthDate) {

  /** 关系缺省是“其他”（设计 2.3 节），应用服务从这里取。 */
  public Relationship relationshipOrDefault() {
    return relationship == null ? Relationship.OTHER : relationship;
  }
}
