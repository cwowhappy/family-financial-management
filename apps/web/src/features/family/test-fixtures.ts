import type {
  FamilyResponse,
  InvitationResponse,
  MemberProfileResponse,
  MembershipResponse,
} from "@/lib/api/types.gen";

/**
 * 家庭测试用的造数工厂（照 `features/app-shell/test-fixtures.ts` 的
 * `aLedger` 那样写）：家庭页、加入页和交易页面的成员相关测试都用这几个，
 * 它们只是造对象的纯函数，不渲染组件，和测试环境无关。
 */

/** 造一个家庭，缺省是创建人自己是管理员的“张家”（头像用接口的缺省键）。 */
export function aFamily(
  overrides: Partial<FamilyResponse> = {},
): FamilyResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60",
    name: "张家",
    avatar: "default",
    status: "ACTIVE",
    myRole: "ADMIN",
    myMembershipId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c61",
    ledgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f",
    memberCount: 1,
    profileCount: 1,
    createdAt: "2026-12-27T08:00:00Z",
    updatedAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** 造一条成员关系，缺省是创建家庭时带上的管理员本人（绑定了档案 张三）。 */
export function aMembership(
  overrides: Partial<MembershipResponse> = {},
): MembershipResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c61",
    userId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    profile: { id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71", name: "张三" },
    role: "ADMIN",
    joinMethod: "CREATED",
    joinedAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}

/** 造一条有效邀请，缺省的码是 8 位、有效期 7 天。 */
export function anInvitation(
  overrides: Partial<InvitationResponse> = {},
): InvitationResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c62",
    code: "ABCDEFGH",
    status: "ACTIVE",
    createdAt: "2026-12-27T08:00:00Z",
    expiresAt: "2027-01-03T08:00:00Z",
    ...overrides,
  };
}

/** 造一条成员档案，缺省是状态正常、没有绑定成员、没有出生日期的 张三。 */
export function aMemberProfile(
  overrides: Partial<MemberProfileResponse> = {},
): MemberProfileResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71",
    name: "张三",
    relationship: "SELF",
    birthDate: null,
    status: "ACTIVE",
    member: null,
    createdAt: "2026-12-27T08:00:00Z",
    updatedAt: "2026-12-27T08:00:00Z",
    ...overrides,
  };
}
