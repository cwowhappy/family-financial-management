package io.github.cwowhappy.familyfinance.ledger.application;

import java.util.UUID;

/**
 * 用户状态正常的成员关系（BR-01：一个用户同时最多一个）（设计 1.4 节的端口）。
 *
 * @param familyId 家庭的标识
 * @param role 用户在这个家庭里的角色
 */
public record ActiveFamilyMembership(UUID familyId, FamilyRoleView role) {}
