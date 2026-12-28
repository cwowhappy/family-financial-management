package io.github.cwowhappy.familyfinance.family.application;

import io.github.cwowhappy.familyfinance.account.application.AuditLogService;
import io.github.cwowhappy.familyfinance.account.application.UserService;
import io.github.cwowhappy.familyfinance.account.application.dto.UserResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.CreateFamilyRequest;
import io.github.cwowhappy.familyfinance.family.application.dto.FamilyResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.MembershipListResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.MembershipProfileResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.MembershipResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.UpdateFamilyRequest;
import io.github.cwowhappy.familyfinance.family.domain.ActiveMembershipView;
import io.github.cwowhappy.familyfinance.family.domain.Family;
import io.github.cwowhappy.familyfinance.family.domain.FamilyMembership;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRole;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.family.domain.Relationship;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyErrorCode;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyException;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerSelectionService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 家庭的应用服务（FS-ACC-03、FS-ACC-05、FS-ACC-08 的创建、当前、修改、成员列表、移除成员和退出； 设计 1.2 节）：转让和解散在后面任务。
 *
 * <p>每个公开方法第一行都是权限判定（设计 2.7 节）：服务端按当前的用户找家庭—— 一个用户同时最多在一个家庭里（BR-01），没有状态正常的成员关系是 404， 响应里没有任何数据；
 * 成员（不是管理员）调只有管理员能做的操作是 403。路径里没有家庭的标识（决策 04）， 请求根本指不到别人的家庭；路径里的成员关系标识不在本家庭时是 404，不区分“不存在”和“在别的家庭”。
 * 聚合里抛的 {@code FamilyException}（业务规则，一律 422）是聚合的第二道保险。
 *
 * <p>事务的边界在公开方法上（代码规范 3.8）；写的操作先 {@link FamilyRepository#findForUpdate} 锁家庭的行， 锁完再读聚合、再检查、再改（决策
 * 01；设计 1.7 节），锁的次序固定：家庭的行在最前，之后才是成员档案、账本的数据。 创建家庭不审计；移除成员审计“移除成员”（FAM-I27），成员退出不在审计清单里（FAM-I31）。
 */
@Service
public class FamilyService {

  private final FamilyRepository families;

  private final MemberProfileRepository memberProfiles;

  private final LedgerService ledgerService;

  private final LedgerSelectionService ledgerSelection;

  private final UserService userService;

  private final AuditLogService auditLogs;

  private final UuidV7Generator idGenerator;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public FamilyService(
      FamilyRepository families,
      MemberProfileRepository memberProfiles,
      LedgerService ledgerService,
      LedgerSelectionService ledgerSelection,
      UserService userService,
      AuditLogService auditLogs,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.families = families;
    this.memberProfiles = memberProfiles;
    this.ledgerService = ledgerService;
    this.ledgerSelection = ledgerSelection;
    this.userService = userService;
    this.auditLogs = auditLogs;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 创建家庭（FS-ACC-03 处理逻辑，FAM-I04 到 I12）：先查这个人没有状态正常的成员关系（BR-01，决策 03）， 建家庭（名称的规则在聚合里断言）、创建人的档案并绑定
   * （FS-ACC-03 处理逻辑第 3 步：姓名取用户的昵称、与本人关系“本人”）， 再建家庭账本、把当前账本切到家庭账本，全部在同一个事务里（BR-09 的账本和预置分类跟着 {@code
   * createFamilyLedger} 的事务）。
   *
   * <p>家庭先 {@code saveAndFlush}（设计 1.2 节末段）：并发的创建由数据库的带条件的唯一索引 {@code
   * ux_family_memberships_active_user} 兜底，撞了翻成 {@code ACC_ALREADY_IN_FAMILY}； 也让紧接着的 {@code select}
   * 的权限判定能看到刚插入的成员关系。
   *
   * <p>创建家庭不审计：审计清单（安全与隐私规范第 7 章）里没有“创建家庭”。
   *
   * @param userId 当前的用户（Controller 从会话里取）
   * @param request 请求
   * @return 201，建好的家庭
   */
  @Transactional
  public FamilyResponse create(UUID userId, CreateFamilyRequest request) {
    if (families.existsActiveMembershipOf(userId)) {
      throw alreadyInFamily();
    }
    Instant now = Instant.now(clock);
    Family family =
        Family.create(
            idGenerator.next(), request.name(), Optional.ofNullable(request.avatar()), userId, now);
    Family saved;
    try {
      saved = families.saveAndFlush(family);
    } catch (DataIntegrityViolationException e) {
      // 唯一索引兜底：同一个用户并发创建家庭，恰好一个成功，另一个走到这里（BR-01，决策 03）。
      // 不再做任何事：直接抛，事务回滚，不会带着已中止的事务继续发语句（照 AuthService.register 里 ACC-I58 的写法；
      // 已知的取舍也照它：不在应用层按约束名甄别——那要引用 Hibernate 或驱动的类型，违反分层规则）
      throw alreadyInFamily();
    }
    FamilyMembership creatorMembership = saved.requireActiveMembership(userId);
    MemberProfile profile =
        MemberProfile.create(
            idGenerator.next(),
            saved.getId(),
            userService.get(userId).nickname(),
            Relationship.SELF,
            null,
            userId,
            BusinessDates.today(clock),
            now);
    profile.bind(creatorMembership.getId(), now);
    memberProfiles.save(profile);
    LedgerResponse ledger =
        ledgerService.createFamilyLedger(saved.getId(), saved.getName(), userId, now);
    ledgerSelection.select(userId, ledger.id());
    return toFamilyResponse(saved, creatorMembership, ledger.id());
  }

  /**
   * 当前的家庭（设计 2.1 节的 {@code GET /families/current}，FAM-I13 到 I16）：没有状态正常的成员关系是 404。
   * 成员数、档案数和家庭账本的标识装进响应；创建家庭时一定建了账本，取不到说明数据出了问题。
   *
   * @param userId 当前的用户
   * @return 当前的家庭
   */
  @Transactional(readOnly = true)
  public FamilyResponse current(UUID userId) {
    Family family = currentFamilyOf(userId);
    FamilyMembership myMembership = family.requireActiveMembership(userId);
    return toFamilyResponse(family, myMembership, familyLedgerIdOf(family.getId()));
  }

  /**
   * 修改家庭的名称和头像（FS-ACC-03 处理逻辑，FAM-I17 到 I19）：先锁家庭的行再判角色（不是管理员 403）， 规则和创建的相同（聚合的 {@code change}
   * 再断言一遍）。家庭账本的名称跟着创建时取的，这里不改它（FAM-I17）。
   *
   * @param userId 当前的用户
   * @param request 请求
   * @return 改完之后的家庭
   */
  @Transactional
  public FamilyResponse update(UUID userId, UpdateFamilyRequest request) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    FamilyMembership myMembership = family.requireActiveMembership(userId);
    requireAdmin(myMembership);
    family.change(request.name(), Optional.ofNullable(request.avatar()), Instant.now(clock));
    families.save(family);
    return toFamilyResponse(family, myMembership, familyLedgerIdOf(familyId));
  }

  /**
   * 家庭的成员列表（设计 2.1 节，FAM-I20、I21）：只含状态正常的成员，管理员在前，其余按加入时间、标识（ {@code activeMemberships}
   * 已经按加入时间、标识排好，这里把管理员提到最前）。用户和绑定的档案各一次取齐， 不给每个成员单独发查询。
   *
   * @param userId 当前的用户
   * @return 成员的列表
   */
  @Transactional(readOnly = true)
  public MembershipListResponse listMemberships(UUID userId) {
    Family family = currentFamilyOf(userId);
    List<FamilyMembership> active = family.activeMemberships();
    // 管理员在前，其余按加入时间、标识（设计 2.1 节；activeMemberships 已按加入时间、标识排）
    List<FamilyMembership> ordered =
        Stream.concat(
                active.stream().filter(membership -> membership.getRole() == FamilyRole.ADMIN),
                active.stream().filter(membership -> membership.getRole() != FamilyRole.ADMIN))
            .toList();
    Map<UUID, UserResponse> usersById =
        userService.listByIds(ordered.stream().map(FamilyMembership::getUserId).toList()).stream()
            .collect(Collectors.toMap(UserResponse::id, Function.identity()));
    Map<UUID, MemberProfile> profilesByMembershipId =
        memberProfiles
            .findByMembershipIds(ordered.stream().map(FamilyMembership::getId).toList())
            .stream()
            .collect(
                Collectors.toMap(
                    profile -> profile.getMembershipId().orElseThrow(), Function.identity()));
    return new MembershipListResponse(
        ordered.stream()
            .map(membership ->
                toMembershipResponse(
                    membership,
                    userOf(usersById, membership.getUserId()),
                    profilesByMembershipId.get(membership.getId())))
            .toList());
  }

  /**
   * 移除成员（FS-ACC-08 处理逻辑第 2、3 步，FAM-I22 到 I27）：先锁家庭的行再判角色（不是管理员 403）； 目标不是本家庭里状态正常的成员关系是 404（设计 2.7
   * 节：不区分“不存在”和“在别的家庭”）。 移除在聚合里做（目标是管理员时聚合抛 {@code ACC_ADMIN_CANNOT_BE_REMOVED}；作废有效邀请也在聚合里）；
   * 目标绑定的档案解绑；审计“移除成员”（FAM-I27）。
   *
   * @param userId 当前的用户（操作人）
   * @param membershipId 要移除的成员关系的标识，从路径里取
   * @param client 发起请求的客户端（审计用）
   */
  @Transactional
  public void removeMember(UUID userId, UUID membershipId, ClientInfo client) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    FamilyMembership myMembership = family.requireActiveMembership(userId);
    requireAdmin(myMembership);
    // 目标：在本家庭状态正常的成员关系里按标识找，找不到是 404（设计 2.7 节）
    UUID targetMembershipId =
        family.activeMemberships().stream()
            .filter(membership -> membership.getId().equals(membershipId))
            .findFirst()
            .orElseThrow(() -> notFound("要移除的成员不在家庭里：" + membershipId))
            .getId();
    Instant now = Instant.now(clock);
    family.removeMember(userId, targetMembershipId, now);
    memberProfiles
        .findByMembershipId(targetMembershipId)
        .ifPresent(profile -> {
          profile.unbind(now);
          memberProfiles.save(profile);
        });
    families.save(family);
    auditLogs.recordFamilyMemberRemoved(userId, familyId, client, now);
  }

  /**
   * 退出家庭（FS-ACC-08 处理逻辑第 1 步，FAM-I28 到 I31）：先锁家庭的行；退出在聚合里做 （管理员不能退出是 {@code
   * ACC_ADMIN_CANNOT_LEAVE}）；本人绑定的档案解绑。 不审计：审计清单（安全与隐私规范第 7 章）里没有“成员退出家庭”（FAM-I31）。
   *
   * @param userId 当前的用户
   */
  @Transactional
  public void leave(UUID userId) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    FamilyMembership myMembership = family.requireActiveMembership(userId);
    Instant now = Instant.now(clock);
    family.leave(userId, now);
    memberProfiles
        .findByMembershipId(myMembership.getId())
        .ifPresent(profile -> {
          profile.unbind(now);
          memberProfiles.save(profile);
        });
    families.save(family);
  }

  /** 当前用户的家庭聚合（读的方法用）：没有状态正常的成员关系是 404；成员关系指向的聚合不在是数据出了问题。 */
  private Family currentFamilyOf(UUID userId) {
    UUID familyId = currentFamilyIdOf(userId);
    return families.findById(familyId).orElseThrow(() -> missingFamily(familyId));
  }

  /** 当前用户状态正常的成员关系指向的家庭（设计 2.7 节）：没有是 404——路径里没有家庭的标识，指不到别人的家庭。 */
  private UUID currentFamilyIdOf(UUID userId) {
    return families
        .findActiveMembershipOf(userId)
        .map(ActiveMembershipView::familyId)
        .orElseThrow(() -> notFound("还没有加入任何家庭"));
  }

  /**
   * 家庭账本的标识（设计 2.1 节的 {@code ledgerId}）：创建家庭时一定建了账本，取不到说明数据出了问题 （照 {@code LedgerService} 取不到账本的口径）。
   */
  private UUID familyLedgerIdOf(UUID familyId) {
    return ledgerService
        .findFamilyLedger(familyId)
        .map(LedgerResponse::id)
        .orElseThrow(() -> new IllegalStateException("家庭还没有家庭账本：" + familyId));
  }

  /** 成员关系对应的用户：成员关系带着指向用户的外键，取不到说明数据出了问题。 */
  private static UserResponse userOf(Map<UUID, UserResponse> usersById, UUID userId) {
    UserResponse user = usersById.get(userId);
    if (user == null) {
      throw new IllegalStateException("成员关系指向的用户不存在：" + userId);
    }
    return user;
  }

  /** 家庭的响应（设计 2.1 节的字段表）。 */
  private FamilyResponse toFamilyResponse(
      Family family, FamilyMembership myMembership, UUID ledgerId) {
    return new FamilyResponse(
        family.getId(),
        family.getName(),
        family.getAvatar(),
        family.getStatus(),
        myMembership.getRole(),
        myMembership.getId(),
        ledgerId,
        family.activeMemberships().size(),
        memberProfiles.countByFamilyId(family.getId()),
        family.getCreatedAt(),
        family.getUpdatedAt());
  }

  /** 成员列表的响应项（设计 2.1 节的字段表）：档案可空（没有绑定时的 {@code profile} 是 null）。 */
  private static MembershipResponse toMembershipResponse(
      FamilyMembership membership, UserResponse user, MemberProfile profile) {
    return new MembershipResponse(
        membership.getId(),
        membership.getUserId(),
        user.username(),
        user.nickname(),
        profile == null ? null : new MembershipProfileResponse(profile.getId(), profile.getName()),
        membership.getRole(),
        membership.getJoinMethod(),
        membership.getJoinedAt());
  }

  /** 操作人不是管理员（GR-05）：403，响应里没有任何数据（设计 2.1、2.7 节）。 */
  private static void requireAdmin(FamilyMembership myMembership) {
    if (myMembership.getRole() != FamilyRole.ADMIN) {
      throw new DomainException(GlobalErrorCode.FORBIDDEN, "只有管理员能做这个操作，请管理员处理");
    }
  }

  /** 已经属于一个家庭（BR-01）：先查和唯一索引兜底是同一个码（决策 03）。 */
  private static FamilyException alreadyInFamily() {
    return new FamilyException(FamilyErrorCode.ACC_ALREADY_IN_FAMILY, "你已经属于一个家庭，不能再创建或加入别的家庭");
  }

  /** 没有状态正常的成员关系，或者路径里的成员关系不在本家庭：404，响应里没有任何数据（设计 2.1、2.7 节）。 */
  private static DomainException notFound(String message) {
    return new DomainException(GlobalErrorCode.NOT_FOUND, message);
  }

  /** 成员关系指向的家庭不在：预料之外的错误（外键保证它存在），和 {@code LedgerService} 的口径一致。 */
  private static IllegalStateException missingFamily(UUID familyId) {
    return new IllegalStateException("成员关系指向的家庭不存在：" + familyId);
  }
}
