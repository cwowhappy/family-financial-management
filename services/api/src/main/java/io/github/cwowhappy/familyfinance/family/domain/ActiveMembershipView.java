package io.github.cwowhappy.familyfinance.family.domain;

import java.util.UUID;

/**
 * 用户状态正常的成员关系的只读视图（BR-01：一个用户同时最多一个）：家庭的标识和角色。 仓储的 {@code findActiveMembershipOf} 返回它，给 {@code
 * ledger} 的端口实现和家庭的接口用，不把聚合带出去。
 *
 * @param familyId 家庭的标识
 * @param role 用户在这个家庭里的角色
 */
public record ActiveMembershipView(UUID familyId, FamilyRole role) {}
