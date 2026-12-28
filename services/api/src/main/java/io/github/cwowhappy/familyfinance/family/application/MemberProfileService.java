package io.github.cwowhappy.familyfinance.family.application;

import io.github.cwowhappy.familyfinance.account.application.UserService;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.LedgerDataPurgeService;
import io.github.cwowhappy.familyfinance.family.application.dto.MemberProfileListResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.MemberProfileMemberResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.MemberProfileRequest;
import io.github.cwowhappy.familyfinance.family.application.dto.MemberProfileResponse;
import io.github.cwowhappy.familyfinance.family.domain.ActiveMembershipView;
import io.github.cwowhappy.familyfinance.family.domain.Family;
import io.github.cwowhappy.familyfinance.family.domain.FamilyMembership;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRole;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyErrorCode;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyException;
import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 成员档案的应用服务（FS-ACC-06 的列表、新增、修改、归档、取消归档、删除；设计 1.3 节）： 接受邀请时新建档案的编排在 {@code InvitationService}（Task
 * 8）， 创建家庭时建创建人的档案在 {@code FamilyService.create}。
 *
 * <p>每个公开方法第一行都是权限判定（设计 2.7 节）：服务端按当前的用户找家庭—— 一个用户同时最多在一个家庭里（BR-01），没有状态正常的成员关系是 404， 响应里没有任何数据。
 * 管理员和成员都能做这六个操作（设计 1.3 节）；只读的成员按权限矩阵（GR-05） 只能看列表，五个写接口是 403（本 feature 不给任何人赋只读的角色，接口的口径和矩阵一致）。
 * 路径里没有家庭的标识（决策 04），请求指不到别人的家庭；路径里的档案标识不在本家庭时是 404， 不区分“不存在”和“在别的家庭”。聚合里抛的 {@code FamilyException}
 * （业务规则，一律 422）是聚合的第二道保险。
 *
 * <p>事务的边界在公开方法上（代码规范 3.8）；写的操作先 {@link FamilyRepository#findForUpdate} 锁家庭的行， 锁完再读聚合、再检查、再改（决策
 * 01；设计 1.7 节），档案的上限（20 个，ACC-R01）也要在锁下数—— 成员档案是和家庭分开的聚合，跨聚合的计数靠家庭的行锁串行起来。锁的次序固定：家庭的行在最前，
 * 之后才是成员档案的数据。 删除档案是物理删除，条件由这里核对：没有绑定、名下没有任何交易（含已删除还没清除的，GR-19）。
 */
@Service
public class MemberProfileService {

  /** 一个家庭的档案上限：20 个（ACC-R01）。 */
  private static final int PROFILE_LIMIT = 20;

  private final FamilyRepository families;

  private final MemberProfileRepository memberProfiles;

  private final LedgerDataPurgeService ledgerDataPurge;

  private final UserService userService;

  private final UuidV7Generator idGenerator;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public MemberProfileService(
      FamilyRepository families,
      MemberProfileRepository memberProfiles,
      LedgerDataPurgeService ledgerDataPurge,
      UserService userService,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.families = families;
    this.memberProfiles = memberProfiles;
    this.ledgerDataPurge = ledgerDataPurge;
    this.userService = userService;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 成员档案的列表（设计 2.3 节，PROF-I02、I03）：状态正常的在前、已归档的在后，各自按创建时间、标识（ {@link
   * MemberProfileRepository#findByFamilyId} 排好的）。绑定了的档案一次取齐成员的用户： 成员关系的标识到用户经家庭的聚合一次映射，用户一次 {@link
   * UserService#listByIds} 取齐（不保证次序，按标识建映射）， {@code member} 装成成员的三样或空。
   *
   * @param userId 当前的用户
   * @param includeArchived 是否包含已归档的档案
   * @return 档案的列表
   */
  @Transactional(readOnly = true)
  public MemberProfileListResponse list(UUID userId, boolean includeArchived) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findById(familyId).orElseThrow(() -> missingFamily(familyId));
    List<MemberProfile> profiles = memberProfiles.findByFamilyId(familyId, includeArchived);
    Map<UUID, UUID> userIdByMembershipId = userIdByMembershipId(family);
    Map<UUID, UserResponse> usersById =
        userService
            .listByIds(
                profiles.stream()
                    .flatMap(profile -> profile.getMembershipId().stream())
                    .map(membershipId -> userIdOf(userIdByMembershipId, membershipId))
                    .distinct()
                    .toList())
            .stream()
            .collect(Collectors.toMap(UserResponse::id, Function.identity()));
    return new MemberProfileListResponse(
        profiles.stream()
            .map(profile -> toResponse(profile, userIdByMembershipId, usersById))
            .toList());
  }

  /**
   * 新增档案（FS-ACC-06 处理逻辑第 2 步，PROF-I04 到 I08）：先锁家庭的行再数上限 （{@code ACC_PROFILE_LIMIT_EXCEEDED}，设计 1.7
   * 节）， 状态正常、没有绑定，姓名和出生日期的规则在聚合里断言。
   *
   * @param userId 当前的用户（创建人）
   * @param request 请求
   * @return 201，建好的档案
   */
  @Transactional
  public MemberProfileResponse create(UUID userId, MemberProfileRequest request) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    requireCanManage(family.requireActiveMembership(userId));
    if (memberProfiles.countByFamilyId(familyId) >= PROFILE_LIMIT) {
      throw new FamilyException(FamilyErrorCode.ACC_PROFILE_LIMIT_EXCEEDED, "家庭的成员档案已有 20 个，不能再新增");
    }
    Instant now = Instant.now(clock);
    MemberProfile profile =
        MemberProfile.create(
            idGenerator.next(),
            familyId,
            request.name(),
            request.relationshipOrDefault(),
            request.birthDate(),
            userId,
            BusinessDates.today(clock),
            now);
    memberProfiles.save(profile);
    // 新建的档案没有绑定，member 一定是空（不用再建成员关系到用户的映射）
    return toResponse(profile, Map.of(), Map.of());
  }

  /**
   * 修改档案（FS-ACC-06 处理逻辑，PROF-I09、I10）：整体替换——没带的字段按缺省值和空写回去； 档案不在本家庭是 404（设计 2.7
   * 节：不区分“不存在”和“在别的家庭”）。 已归档的档案也能改（PROF-I12：改档案不动状态）。
   *
   * @param userId 当前的用户
   * @param profileId 要修改的档案的标识，从路径里取
   * @param request 请求
   * @return 改完之后的档案
   */
  @Transactional
  public MemberProfileResponse update(UUID userId, UUID profileId, MemberProfileRequest request) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    requireCanManage(family.requireActiveMembership(userId));
    MemberProfile profile = profileOf(familyId, profileId);
    profile.change(
        request.name(),
        request.relationshipOrDefault(),
        request.birthDate(),
        BusinessDates.today(clock),
        Instant.now(clock));
    memberProfiles.save(profile);
    Map<UUID, UUID> userIdByMembershipId = userIdByMembershipId(family);
    return toResponse(profile, userIdByMembershipId, usersByIdOf(profile, userIdByMembershipId));
  }

  /**
   * 归档档案（FS-ACC-06 处理逻辑第 2 步，PROF-I13、I14）：绑定中的档案不能归档 （{@code
   * ACC_PROFILE_IN_USE}，聚合里断言）；已经是已归档时不变（PROF-I15）。 归档是状态，数据保留，历史流水不受影响。
   *
   * @param userId 当前的用户
   * @param profileId 要归档的档案的标识，从路径里取
   * @return 归档之后的档案
   */
  @Transactional
  public MemberProfileResponse archive(UUID userId, UUID profileId) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    requireCanManage(family.requireActiveMembership(userId));
    MemberProfile profile = profileOf(familyId, profileId);
    profile.archive(Instant.now(clock));
    memberProfiles.save(profile);
    Map<UUID, UUID> userIdByMembershipId = userIdByMembershipId(family);
    return toResponse(profile, userIdByMembershipId, usersByIdOf(profile, userIdByMembershipId));
  }

  /**
   * 取消归档（FS-ACC-06 处理逻辑第 2 步，PROF-I15、I16）：已经是正常状态时不变（PROF-I15）。
   *
   * @param userId 当前的用户
   * @param profileId 要取消归档的档案的标识，从路径里取
   * @return 取消归档之后的档案
   */
  @Transactional
  public MemberProfileResponse unarchive(UUID userId, UUID profileId) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    requireCanManage(family.requireActiveMembership(userId));
    MemberProfile profile = profileOf(familyId, profileId);
    profile.unarchive(Instant.now(clock));
    memberProfiles.save(profile);
    Map<UUID, UUID> userIdByMembershipId = userIdByMembershipId(family);
    return toResponse(profile, userIdByMembershipId, usersByIdOf(profile, userIdByMembershipId));
  }

  /**
   * 删除档案（FS-ACC-06 处理逻辑第 3 步，PROF-I17 到 I20）：物理删除（删除和归档是两回事，设计 1.3 节）， 条件由这里核对——绑定中是 {@code
   * ACC_PROFILE_IN_USE}；名下有交易（含已删除还没清除的， GR-19，经 {@link
   * LedgerDataPurgeService#memberProfileInUse}）也是 {@code ACC_PROFILE_IN_USE}。
   *
   * @param userId 当前的用户
   * @param profileId 要删除的档案的标识，从路径里取
   */
  @Transactional
  public void delete(UUID userId, UUID profileId) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    requireCanManage(family.requireActiveMembership(userId));
    MemberProfile profile = profileOf(familyId, profileId);
    if (profile.getMembershipId().isPresent()) {
      throw new FamilyException(FamilyErrorCode.ACC_PROFILE_IN_USE, "档案绑定着成员，先解绑（成员离开时自动解绑）再删除");
    }
    if (ledgerDataPurge.memberProfileInUse(profileId)) {
      throw new FamilyException(FamilyErrorCode.ACC_PROFILE_IN_USE, "档案名下还有流水，不能删除");
    }
    memberProfiles.delete(profile);
  }

  /** 当前用户状态正常的成员关系指向的家庭（设计 2.7 节）：没有是 404——路径里没有家庭的标识，指不到别人的家庭。 */
  private UUID currentFamilyIdOf(UUID userId) {
    return families
        .findActiveMembershipOf(userId)
        .map(ActiveMembershipView::familyId)
        .orElseThrow(() -> notFound("还没有加入任何家庭"));
  }

  /** 档案按家庭和标识读（设计 2.7 节）：不在本家庭时为空，一律 404。 */
  private MemberProfile profileOf(UUID familyId, UUID profileId) {
    return memberProfiles
        .findByFamilyIdAndId(familyId, profileId)
        .orElseThrow(() -> notFound("成员档案不在本家庭：" + profileId));
  }

  /** 成员关系的标识到用户的映射（家庭的聚合带着成员关系）。 */
  private static Map<UUID, UUID> userIdByMembershipId(Family family) {
    return family.activeMemberships().stream()
        .collect(Collectors.toMap(FamilyMembership::getId, FamilyMembership::getUserId));
  }

  /** 一份档案绑定的成员对应的用户（写接口的单份响应用）：绑定的用户单独取一次；没有绑定时是空映射。 */
  private Map<UUID, UserResponse> usersByIdOf(
      MemberProfile profile, Map<UUID, UUID> userIdByMembershipId) {
    return profile
        .getMembershipId()
        .map(membershipId -> userIdOf(userIdByMembershipId, membershipId))
        .map(userId -> userService.get(userId))
        .map(user -> Map.<UUID, UserResponse>of(user.id(), user))
        .orElse(Map.of());
  }

  /** 档案的响应（设计 2.3 节的字段表）：绑定着的成员装 {@code member}，没有绑定时是 {@code null}。 */
  private MemberProfileResponse toResponse(
      MemberProfile profile,
      Map<UUID, UUID> userIdByMembershipId,
      Map<UUID, UserResponse> usersById) {
    MemberProfileMemberResponse member =
        profile
            .getMembershipId()
            .map(membershipId -> memberOf(userIdByMembershipId, usersById, membershipId))
            .orElse(null);
    return new MemberProfileResponse(
        profile.getId(),
        profile.getName(),
        profile.getRelationship(),
        profile.getBirthDate().orElse(null),
        profile.getStatus(),
        member,
        profile.getCreatedAt(),
        profile.getUpdatedAt());
  }

  /** 绑定的成员三样：成员关系的标识换出用户，再从取齐的用户里装。 */
  private MemberProfileMemberResponse memberOf(
      Map<UUID, UUID> userIdByMembershipId, Map<UUID, UserResponse> usersById, UUID membershipId) {
    UserResponse user = usersById.get(userIdOf(userIdByMembershipId, membershipId));
    if (user == null) {
      throw new IllegalStateException("档案绑定的成员对应的用户不存在");
    }
    return new MemberProfileMemberResponse(user.id(), user.nickname(), user.username());
  }

  /** 成员关系对应的用户标识：绑定的成员关系不在状态正常的成员关系里说明数据出了问题（成员离开时档案已解绑）。 */
  private static UUID userIdOf(Map<UUID, UUID> userIdByMembershipId, UUID membershipId) {
    UUID userId = userIdByMembershipId.get(membershipId);
    if (userId == null) {
      throw new IllegalStateException("档案绑定的成员关系不是状态正常的成员：" + membershipId);
    }
    return userId;
  }

  /** 只读的成员不能管理档案（GR-05 的只读一列，MANAGE_MEMBER_PROFILE 是假）：403。管理员和成员都可以。 */
  private static void requireCanManage(FamilyMembership myMembership) {
    if (myMembership.getRole() == FamilyRole.READ_ONLY) {
      throw new DomainException(GlobalErrorCode.FORBIDDEN, "只读的成员不能管理成员档案");
    }
  }

  /** 没有状态正常的成员关系，或者路径里的档案不在本家庭：404，响应里没有任何数据（设计 2.3、2.7 节）。 */
  private static DomainException notFound(String message) {
    return new DomainException(GlobalErrorCode.NOT_FOUND, message);
  }

  /** 成员关系指向的家庭不在：预料之外的错误（外键保证它存在），和 {@code FamilyService} 的口径一致。 */
  private static IllegalStateException missingFamily(UUID familyId) {
    return new IllegalStateException("成员关系指向的家庭不存在：" + familyId);
  }
}
