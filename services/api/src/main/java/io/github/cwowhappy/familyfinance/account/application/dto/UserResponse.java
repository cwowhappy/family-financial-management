package io.github.cwowhappy.familyfinance.account.application.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * 用户（设计 2.1 节的注册、登录响应）：接口层不碰领域对象（代码规范 3.6），字段从聚合抄出来。
 *
 * <p>每个字段都标了必填：它们实际一定出现（nickname 在聚合里缺省时补默认值，列也是 NOT NULL）， 契约里不标的话前端生成的类型全是可选的。可空的三个绑定字段同样标
 * REQUIRED、加 {@code nullable}（F-006 设计 2.3 节）：键一定出现、值可以是 null——没绑定就是 null。
 *
 * <p>完整的手机号只出现在“本人”的映射上（{@code UserService} 的 {@code get}、注册登录、改密码、绑定解绑）； “看别人”的查找映射 （{@code
 * UserService.listByIds}，family 的两个服务取用户名和昵称的上下文）不填 phone 和绑定时刻 （需求第 36 条；设计 2.3 节，ENC-U09
 * 钉住）。微信只给标记，不返回微信的标识（需求第 21 条）。
 *
 * @param id 用户的标识
 * @param username 用户名（小写）
 * @param nickname 昵称
 * @param mustChangePassword 是否必须先改密码
 * @param createdAt 注册的时刻
 * @param phone 本人绑定的手机号，E.164 的规范形式，没绑定是 null；“看别人”的映射恒为 null
 * @param phoneBoundAt 绑定手机号的时刻，没绑定是 null；“看别人”的映射恒为 null（绑定时刻同属别人的账号信息，查找映射只需要用户名和昵称）
 * @param wechatBound 是否绑定了微信（只给标记）
 */
public record UserResponse(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID id,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String username,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String nickname,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean mustChangePassword,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant createdAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String phone,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) Instant phoneBoundAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean wechatBound) {}
