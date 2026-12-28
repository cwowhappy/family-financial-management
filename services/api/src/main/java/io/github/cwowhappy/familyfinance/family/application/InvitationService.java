package io.github.cwowhappy.familyfinance.family.application;

import io.github.cwowhappy.familyfinance.account.application.AuditLogService;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationAcceptRequest;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationAcceptResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationCheckResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationProfileResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.NewMemberProfileRequest;
import io.github.cwowhappy.familyfinance.family.domain.ActiveMembershipView;
import io.github.cwowhappy.familyfinance.family.domain.Family;
import io.github.cwowhappy.familyfinance.family.domain.FamilyMembership;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRole;
import io.github.cwowhappy.familyfinance.family.domain.Invitation;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.family.domain.ProfileStatus;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyErrorCode;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyException;
import io.github.cwowhappy.familyfinance.family.domain.service.InvitationCodeGenerator;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerSelectionService;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.ledger.application.dto.LedgerResponse;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 邀请的应用服务（FS-ACC-04 的生成、查看、校验、接受；设计 1.2 节的表）：生成的和查看的在 {@code FamilyController}， 校验和接受在 {@code
 * InvitationController}。
 *
 * <p>每个公开方法第一行都是权限判定（设计 2.7 节）：生成和查看按“当前用户的家庭”找——没有状态正常的成员关系是 404， 成员（不是管理员）是 403；
 * 校验和接受凭邀请码找到邀请，邀请带着家庭，接受时锁的是那个家庭的行。 写操作先 {@link FamilyRepository#findForUpdate}
 * 锁家庭的行，锁完再读聚合、再检查、再改 （决策 01；设计 1.7 节）。 校验的三项（邀请有效、没有状态正常的成员关系、家庭没满）在接受时锁下再判一遍，不信任 check 的结果（设计 2.2
 * 节）。
 *
 * <p>邀请码的规范化只有一处（设计 2.2 节末段）：{@link InvitationCodeGenerator#normalize} 加 {@link
 * InvitationCodeGenerator#hasValidFormat}，check、accept 都调它。 事务的边界在公开方法上（代码规范
 * 3.8）；生成邀请审计“生成邀请”（INV-I35）、 接受审计“成员加入”（安全与隐私规范第 7 章）。
 */
@Service
public class InvitationService {

  /** 一个家庭的成员上限：10 个（ACC-R01）。人数在聚合里数，这里的常数给 check 的编排用（聚合的断言是第二道保险）。 */
  private static final int MEMBER_LIMIT = 10;

  /** 一个家庭的档案上限：20 个（ACC-R01），加入时新建档案的核对用。 */
  private static final int PROFILE_LIMIT = 20;

  private final FamilyRepository families;

  private final MemberProfileRepository memberProfiles;

  private final LedgerService ledgerService;

  private final LedgerSelectionService ledgerSelection;

  private final AuditLogService auditLogs;

  private final InvitationCodeGenerator codeGenerator;

  private final UuidV7Generator idGenerator;

  /** 应用里取当前时间的唯一入口（CLAUDE.md）。 */
  private final Clock clock;

  public InvitationService(
      FamilyRepository families,
      MemberProfileRepository memberProfiles,
      LedgerService ledgerService,
      LedgerSelectionService ledgerSelection,
      AuditLogService auditLogs,
      InvitationCodeGenerator codeGenerator,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.families = families;
    this.memberProfiles = memberProfiles;
    this.ledgerService = ledgerService;
    this.ledgerSelection = ledgerSelection;
    this.auditLogs = auditLogs;
    this.codeGenerator = codeGenerator;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 生成邀请（FS-ACC-04 处理逻辑第 1、2 步，INV-I03 到 I09）：不是管理员 403； 家庭满 10 个时聚合抛 {@code
   * ACC_MEMBER_LIMIT_EXCEEDED} （聚合的第一步先判，生成之前，省得白生成）； 生成一个没被用过的码（{@link
   * InvitationCodeGenerator#next} 加 {@link FamilyRepository#invitationCodeExists} 查重，决策 12）；
   * 重新生成时分两步保存（设计 1.2 节末段）：聚合的第一步作废旧邀请并立即刷出去， 第二步再加新的—— Hibernate 刷出去的次序是先插入、后更新，作废和新增放在同一步里，
   * 新邀请的插入会先于旧邀请的更新发出去，撞 {@code ux_invitations_family_active} （INV-I05 先用单步的写法验过这个说法）。
   * 审计“生成邀请”（INV-I35）。
   *
   * @param userId 当前的用户（Controller 从会话里取）
   * @param client 发起请求的客户端（审计用）
   * @return 201，生成的邀请
   */
  @Transactional
  public InvitationResponse issue(UUID userId, ClientInfo client) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    FamilyMembership myMembership = family.requireActiveMembership(userId);
    requireAdmin(myMembership);
    Instant now = Instant.now(clock);
    // 两步保存（设计 1.2 节末段）：先作废旧邀请并刷出去，再生成没被用过的码、加新的
    family.beginInvitationIssue(userId, now);
    families.saveAndFlush(family);
    String code = unusedCode();
    family.completeInvitationIssue(userId, code, now);
    families.save(family);
    auditLogs.recordFamilyInvitationCreated(userId, familyId, client, now);
    Invitation invitation = family.activeInvitation(now).orElseThrow();
    return toResponse(invitation);
  }

  /**
   * 当前有效的邀请（设计 2.1 节，INV-I07、I10 到 I12）：不是管理员 403； 有效且没过期的邀请，没有是 404。过期的按无效处理、不改状态（设计 2.2 节）。
   * 只读，不锁家庭的行。
   *
   * @param userId 当前的用户
   * @return 有效的邀请，没有时 404
   */
  @Transactional(readOnly = true)
  public InvitationResponse active(UUID userId) {
    UUID familyId = currentFamilyIdOf(userId);
    Family family = families.findById(familyId).orElseThrow(() -> missingFamily(familyId));
    FamilyMembership myMembership = family.requireActiveMembership(userId);
    requireAdmin(myMembership);
    return family
        .activeInvitation(Instant.now(clock))
        .map(InvitationService::toResponse)
        .orElseThrow(() -> notFound("家庭里没有有效的邀请"));
  }

  /**
   * 校验邀请（FS-ACC-04 处理逻辑第 5、6 步，INV-I14 到 I20）：规范化之后按设计的次序判—— 邀请有效（码在这个家庭里、状态有效、没过期，{@code
   * ACC_INVITATION_INVALID}）、 这个人没有状态正常的成员关系（在本家庭是 {@code ACC_ALREADY_MEMBER}，在别的家庭是 {@code
   * ACC_ALREADY_IN_FAMILY}）、 家庭没满（{@code ACC_MEMBER_LIMIT_EXCEEDED}）；都不通过时不返回家庭名称。通过后返回家庭名称、有效期至、
   * 还没有绑定的状态正常的档案。不改任何数据（INV-I20），不锁家庭的行（按码找到家庭之后直接读）。
   *
   * @param userId 当前的用户
   * @param rawCode 请求里的邀请码（原样，规范化在这里做）
   * @return 家庭名称、有效期至、未绑定的档案
   */
  @Transactional(readOnly = true)
  public InvitationCheckResponse check(UUID userId, String rawCode) {
    String code = normalizeOrThrow(rawCode);
    UUID familyId =
        families.findByInvitationCode(code).orElseThrow(InvitationService::invitationInvalid);
    Family family = families.findById(familyId).orElseThrow(() -> missingFamily(familyId));
    Instant now = Instant.now(clock);
    Invitation invitation = activeInvitationOf(family, code, now);
    // 这个人有状态正常的成员关系时：在本家庭是 ACC_ALREADY_MEMBER，在别的家庭是 ACC_ALREADY_IN_FAMILY
    if (hasActiveMembership(family, userId)) {
      throw new FamilyException(FamilyErrorCode.ACC_ALREADY_MEMBER, "你已经在这个家庭里，不需要再加入");
    }
    if (families.existsActiveMembershipOf(userId)) {
      throw alreadyInFamily();
    }
    if (family.activeMemberships().size() >= MEMBER_LIMIT) {
      throw new FamilyException(FamilyErrorCode.ACC_MEMBER_LIMIT_EXCEEDED, "家庭成员已满 10 人，不能再加入");
    }
    List<InvitationProfileResponse> unboundProfiles =
        memberProfiles.findByFamilyId(familyId, false).stream()
            .filter(profile -> profile.getMembershipId().isEmpty())
            .map(profile ->
                new InvitationProfileResponse(
                    profile.getId(), profile.getName(), profile.getRelationship()))
            .toList();
    return new InvitationCheckResponse(
        family.getName(), invitation.getExpiresAt(), unboundProfiles);
  }

  /**
   * 接受邀请（FS-ACC-04 处理逻辑第 6 到 8 步，INV-I22 到 I30）：规范化；按码找到家庭、锁它的行； check 的三项在锁下再判一遍（不信任 check 的结果）。
   * 档案二选一（都没有或都带了是 {@code VALIDATION_FAILED}，明细照 {@code Transaction.change} 的写法）： 带 {@code
   * profileId} 时核对档案是本家庭的、没有绑定、状态正常（{@code ACC_PROFILE_NOT_BINDABLE}）； 带 {@code newProfile}
   * 时数上限（{@code ACC_PROFILE_LIMIT_EXCEEDED}，锁下数，设计 1.7 节）。 邀请变已使用、加成员关系在聚合里做；绑定的成员关系在 {@code
   * acceptInvitation} 之后才有标识，所以先聚合、再从 {@code activeMemberships()} 里找标识、再绑定档案。
   * 家庭先保存并刷出去（权限判定要看到刚插入的成员关系，设计 1.2 节末段； BR-01 的唯一索引在这里兜底，撞了翻成 {@code ACC_ALREADY_IN_FAMILY}，照
   * {@code FamilyService.create} 的写法）， 再保存档案（成员关系的行必须先在，档案的外键才过得去）； 把当前账本切到家庭账本；审计“成员加入”。
   *
   * @param userId 当前的用户
   * @param request 请求（码、二选一的档案）
   * @param client 发起请求的客户端（审计用）
   * @return 家庭和家庭账本的标识
   */
  @Transactional
  public InvitationAcceptResponse accept(
      UUID userId, InvitationAcceptRequest request, ClientInfo client) {
    UUID profileId = request.profileId();
    NewMemberProfileRequest newProfile = request.newProfile();
    if (profileId == null && newProfile == null) {
      throw conditional("profileId", "REQUIRED", "要绑定已有的档案或新建一个档案，两个都没有");
    }
    if (profileId != null && newProfile != null) {
      throw conditional("newProfile", "UNEXPECTED", "绑定已有的档案和新建档案只能选一个");
    }
    String code = normalizeOrThrow(request.code());
    UUID familyId =
        families.findByInvitationCode(code).orElseThrow(InvitationService::invitationInvalid);
    Family family = families.findForUpdate(familyId).orElseThrow(() -> missingFamily(familyId));
    Instant now = Instant.now(clock);
    // check 的三项在锁下再判一遍（不信任 check 的结果）：邀请有效；没有状态正常的成员关系；家庭没满
    activeInvitationOf(family, code, now);
    if (hasActiveMembership(family, userId)) {
      throw new FamilyException(FamilyErrorCode.ACC_ALREADY_MEMBER, "已经是这个家庭的成员，不能再接受邀请");
    }
    if (families.existsActiveMembershipOf(userId)) {
      throw alreadyInFamily();
    }
    if (family.activeMemberships().size() >= MEMBER_LIMIT) {
      throw new FamilyException(FamilyErrorCode.ACC_MEMBER_LIMIT_EXCEEDED, "家庭成员已满 10 人，不能再加入");
    }
    // 档案二选一：核对在聚合接受之前做（都不需要成员关系的标识），绑定在之后做（标识那时才有）
    MemberProfile existingProfile = null;
    if (profileId != null) {
      existingProfile =
          memberProfiles
              .findByFamilyIdAndId(familyId, profileId)
              .filter(profile ->
                  profile.getMembershipId().isEmpty()
                      && profile.getStatus() == ProfileStatus.ACTIVE)
              .orElseThrow(() ->
                  new FamilyException(
                      FamilyErrorCode.ACC_PROFILE_NOT_BINDABLE, "要绑定的档案不是本家庭的、已经绑定或者已归档"));
    } else if (memberProfiles.countByFamilyId(familyId) >= PROFILE_LIMIT) {
      throw new FamilyException(FamilyErrorCode.ACC_PROFILE_LIMIT_EXCEEDED, "家庭的成员档案已有 20 个，不能再新建");
    }

    family.acceptInvitation(userId, code, now);
    UUID membershipId =
        family.activeMemberships().stream()
            .filter(membership -> membership.getUserId().equals(userId))
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("刚加入的成员关系不在聚合里：" + userId))
            .getId();
    Family saved;
    try {
      saved = families.saveAndFlush(family);
    } catch (DataIntegrityViolationException e) {
      // 唯一索引兜底：同一个人并发接受两家的邀请，恰好一个成功，另一个走到这里（BR-01，决策 03）。
      // 不再做任何事：直接抛，事务回滚，不会带着已中止的事务继续发语句（照 FamilyService.create 的写法）
      throw alreadyInFamily();
    }
    if (existingProfile != null) {
      existingProfile.bind(membershipId, now);
      memberProfiles.save(existingProfile);
    } else {
      MemberProfile created =
          MemberProfile.create(
              idGenerator.next(),
              saved.getId(),
              newProfile.name(),
              newProfile.relationshipOrDefault(),
              null,
              userId,
              BusinessDates.today(clock),
              now);
      created.bind(membershipId, now);
      memberProfiles.save(created);
    }
    UUID ledgerId = familyLedgerIdOf(saved.getId());
    ledgerSelection.select(userId, ledgerId);
    auditLogs.recordFamilyMemberJoined(userId, saved.getId(), client, now);
    return new InvitationAcceptResponse(saved.getId(), ledgerId);
  }

  /** 当前用户状态正常的成员关系指向的家庭（设计 2.7 节）：没有是 404——生成、查看按“当前用户的家庭”找。 */
  private UUID currentFamilyIdOf(UUID userId) {
    return families
        .findActiveMembershipOf(userId)
        .map(ActiveMembershipView::familyId)
        .orElseThrow(() -> notFound("还没有加入任何家庭"));
  }

  /** 一个没有状态正常的成员关系的用户是不是这个家庭里的成员（check 的第二项，先本家庭、再别的家庭）。 */
  private static boolean hasActiveMembership(Family family, UUID userId) {
    return family.activeMemberships().stream()
        .anyMatch(membership -> membership.getUserId().equals(userId));
  }

  /** 这个家庭里码对得上、状态有效、没过期的邀请（check 的第一项）；过期的按无效处理、不改状态。 */
  private static Invitation activeInvitationOf(Family family, String code, Instant now) {
    return family
        .activeInvitation(now)
        .filter(invitation -> invitation.getCode().equals(code))
        .orElseThrow(InvitationService::invitationInvalid);
  }

  /** 邀请码的规范化（设计 2.2 节末段的唯一一处）加格式核对，不合格式是 ACC_INVITATION_INVALID。 */
  private static String normalizeOrThrow(String rawCode) {
    String code = InvitationCodeGenerator.normalize(rawCode);
    if (!InvitationCodeGenerator.hasValidFormat(code)) {
      throw invitationInvalid();
    }
    return code;
  }

  /** 生成一个没被用过的邀请码：全局唯一（ux_invitations_code），查重在生成前（决策 12）。 */
  private String unusedCode() {
    String code = codeGenerator.next();
    while (families.invitationCodeExists(code)) {
      code = codeGenerator.next();
    }
    return code;
  }

  /** 家庭账本的标识：创建家庭时一定建了账本，取不到说明数据出了问题（照 FamilyService 的口径）。 */
  private UUID familyLedgerIdOf(UUID familyId) {
    return ledgerService
        .findFamilyLedger(familyId)
        .map(LedgerResponse::id)
        .orElseThrow(() -> new IllegalStateException("家庭还没有家庭账本：" + familyId));
  }

  /** 邀请的响应（设计 2.1 节的字段表）。 */
  private static InvitationResponse toResponse(Invitation invitation) {
    return new InvitationResponse(
        invitation.getId(),
        invitation.getCode(),
        invitation.getStatus(),
        invitation.getCreatedAt(),
        invitation.getExpiresAt());
  }

  /** 操作人不是管理员（GR-05）：403，响应里没有任何数据（设计 2.1、2.7 节）。 */
  private static void requireAdmin(FamilyMembership myMembership) {
    if (myMembership.getRole() != FamilyRole.ADMIN) {
      throw new DomainException(GlobalErrorCode.FORBIDDEN, "只有管理员能做这个操作，请管理员处理");
    }
  }

  /** 条件必填的核对（二选一）：VALIDATION_FAILED 加明细，照 Transaction.change 抛明细的写法。 */
  private static DomainException conditional(String field, String code, String message) {
    return new DomainException(
        GlobalErrorCode.VALIDATION_FAILED, message, List.of(new ErrorDetail(field, code, message)));
  }

  /** 邀请码不是 8 位或字符不对；邀请不存在、已过期、已失效、已使用（设计 2.5 节）。 */
  private static FamilyException invitationInvalid() {
    return new FamilyException(FamilyErrorCode.ACC_INVITATION_INVALID, "邀请码不存在、已失效或已过期，请联系管理员重新生成");
  }

  /** 已经属于一个家庭（BR-01）：先查和唯一索引兜底是同一个码（决策 03）。 */
  private static FamilyException alreadyInFamily() {
    return new FamilyException(FamilyErrorCode.ACC_ALREADY_IN_FAMILY, "你已经属于一个家庭，请先退出当前家庭再加入别的家庭");
  }

  /** 没有状态正常的成员关系，或者没有有效的邀请：404，响应里没有任何数据（设计 2.1、2.7 节）。 */
  private static DomainException notFound(String message) {
    return new DomainException(GlobalErrorCode.NOT_FOUND, message);
  }

  /** 成员关系指向的家庭不在：预料之外的错误（外键保证它存在），和 FamilyService 的口径一致。 */
  private static IllegalStateException missingFamily(UUID familyId) {
    return new IllegalStateException("成员关系指向的家庭不存在：" + familyId);
  }
}
