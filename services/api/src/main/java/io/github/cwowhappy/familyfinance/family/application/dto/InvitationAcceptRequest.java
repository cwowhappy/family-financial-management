package io.github.cwowhappy.familyfinance.family.application.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;

/**
 * 接受邀请的请求（设计 2.2 节的 {@code POST /invitations/accept}）：{@code profileId} 和 {@code newProfile}
 * 二选一——都没有或都带了是 {@code VALIDATION_FAILED}（明细 {@code profileId}、{@code REQUIRED} / {@code
 * newProfile}、{@code UNEXPECTED}）。 二选一的规则是条件必填，不在边缘拦，由应用服务判（照 {@code Transaction.change} 抛明细的写法）；
 * 边缘只校验 {@code code}（Bean Validation，明细码用约束的名字）和 {@code newProfile} 的约束（字段上的 {@code Valid}
 * 级联下去，缺姓名也是边缘的格式问题）。
 *
 * <p>两个可选项都是引用类型：Jackson 3 对基本类型的字段遇到 {@code null} 会报 400，不能拆箱。
 *
 * @param code 邀请码，8 位，输入时不区分大小写
 * @param profileId 要绑定的已有档案（家庭里还没有绑定的），和 {@code newProfile} 二选一
 * @param newProfile 要新建的档案（姓名、和本人的关系），和 {@code profileId} 二选一
 */
public record InvitationAcceptRequest(
    @NotBlank(message = "邀请码不能为空") String code,
    UUID profileId,
    @Valid NewMemberProfileRequest newProfile) {}
