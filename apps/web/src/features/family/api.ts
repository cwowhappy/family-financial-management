import { apiClient } from "@/lib/api-client";
import type {
  CreateFamilyRequest,
  DissolveFamilyRequest,
  FamilyResponse,
  InvitationAcceptRequest,
  InvitationAcceptResponse,
  InvitationCheckResponse,
  InvitationCodeRequest,
  InvitationResponse,
  MemberProfileListResponse,
  MemberProfileRequest,
  MemberProfileResponse,
  MembershipListResponse,
  TransferAdminRequest,
  UpdateFamilyRequest,
} from "@/lib/api/types.gen";

/**
 * 家庭相关接口的调用（设计 2.1 到 2.3）。路径里没有家庭的标识：服务端按
 * 当前的用户找“当前用户的家庭”。写接口不要求幂等键（不改资金，设计 2.1）。
 */

/** 创建家庭（接口契约：POST /families，201 返回建好的家庭；已属于家庭时是 ACC_ALREADY_IN_FAMILY）。 */
export function createFamily(
  body: CreateFamilyRequest,
): Promise<FamilyResponse> {
  return apiClient.post<FamilyResponse>("/families", body);
}

/** 修改当前家庭的名称和头像（接口契约：PUT /families/current，200 返回改后的家庭）。 */
export function updateFamily(
  body: UpdateFamilyRequest,
): Promise<FamilyResponse> {
  return apiClient.put<FamilyResponse>("/families/current", body);
}

/** 当前家庭的成员列表，只含状态正常的（接口契约：GET /families/current/memberships，200）。 */
export function fetchMemberships(): Promise<MembershipListResponse> {
  return apiClient.get<MembershipListResponse>("/families/current/memberships");
}

/** 移除成员（管理员；接口契约：DELETE /families/current/memberships/{membershipId}，成功 204）。 */
export function removeMember(membershipId: string): Promise<void> {
  return apiClient.delete<void>(
    `/families/current/memberships/${membershipId}`,
  );
}

/** 自己退出家庭（接口契约：DELETE /families/current/memberships/me，成功 204）。 */
export function leaveFamily(): Promise<void> {
  return apiClient.delete<void>("/families/current/memberships/me");
}

/** 转让管理员（接口契约：PUT /families/current/admin，200 返回家庭）。 */
export function transferFamilyAdmin(
  body: TransferAdminRequest,
): Promise<FamilyResponse> {
  return apiClient.put<FamilyResponse>("/families/current/admin", body);
}

/** 解散家庭，账本的数据随之删除（接口契约：POST /families/current/dissolve，200 没有内容）。 */
export function dissolveFamily(body: DissolveFamilyRequest): Promise<void> {
  return apiClient.post<void>("/families/current/dissolve", body);
}

/** 生成一条新的邀请，旧的随之失效（接口契约：POST /families/current/invitations，201 返回邀请）。 */
export function issueInvitation(): Promise<InvitationResponse> {
  return apiClient.post<InvitationResponse>(
    "/families/current/invitations",
    undefined,
  );
}

/** 当前的有效邀请，没有是 404（接口契约：GET /families/current/invitations/active，200）。 */
export function fetchActiveInvitation(): Promise<InvitationResponse> {
  return apiClient.get<InvitationResponse>(
    "/families/current/invitations/active",
  );
}

/** 查看邀请：通过时返回家庭名称、有效期至和还没绑定的档案（接口契约：POST /invitations/check，200）。 */
export function checkInvitation(
  body: InvitationCodeRequest,
): Promise<InvitationCheckResponse> {
  return apiClient.post<InvitationCheckResponse>("/invitations/check", body);
}

/** 接受邀请：绑定已有档案或新建一个（接口契约：POST /invitations/accept，200 返回家庭和账本的标识）。 */
export function acceptInvitation(
  body: InvitationAcceptRequest,
): Promise<InvitationAcceptResponse> {
  return apiClient.post<InvitationAcceptResponse>("/invitations/accept", body);
}

/**
 * 当前家庭的成员档案列表（接口契约：GET /families/current/member-profiles，
 * 200）。`includeArchived` 为真时连已归档的一起返回。
 */
export function fetchMemberProfiles(options: {
  includeArchived: boolean;
}): Promise<MemberProfileListResponse> {
  const query = options.includeArchived ? "?includeArchived=true" : "";
  return apiClient.get<MemberProfileListResponse>(
    `/families/current/member-profiles${query}`,
  );
}

/** 新增成员档案（接口契约：POST /families/current/member-profiles，201 返回建好的档案）。 */
export function createMemberProfile(
  body: MemberProfileRequest,
): Promise<MemberProfileResponse> {
  return apiClient.post<MemberProfileResponse>(
    "/families/current/member-profiles",
    body,
  );
}

/**
 * 修改成员档案（接口契约：PUT /families/current/member-profiles/{profileId}，
 * 200 返回改后的档案）。正文是整体替换：选填项不带等于清掉。
 */
export function updateMemberProfile(
  profileId: string,
  body: MemberProfileRequest,
): Promise<MemberProfileResponse> {
  return apiClient.put<MemberProfileResponse>(
    `/families/current/member-profiles/${profileId}`,
    body,
  );
}

/** 归档成员档案（接口契约：POST …/member-profiles/{profileId}/archive，200 返回档案）。 */
export function archiveMemberProfile(
  profileId: string,
): Promise<MemberProfileResponse> {
  return apiClient.post<MemberProfileResponse>(
    `/families/current/member-profiles/${profileId}/archive`,
    undefined,
  );
}

/** 取消归档成员档案（接口契约：POST …/member-profiles/{profileId}/unarchive，200 返回档案）。 */
export function unarchiveMemberProfile(
  profileId: string,
): Promise<MemberProfileResponse> {
  return apiClient.post<MemberProfileResponse>(
    `/families/current/member-profiles/${profileId}/unarchive`,
    undefined,
  );
}

/** 删除成员档案（接口契约：DELETE …/member-profiles/{profileId}，成功 204）。 */
export function deleteMemberProfile(profileId: string): Promise<void> {
  return apiClient.delete<void>(
    `/families/current/member-profiles/${profileId}`,
  );
}
