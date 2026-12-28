package io.github.cwowhappy.familyfinance.support;

import io.github.cwowhappy.familyfinance.family.domain.Family;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRole;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.family.domain.Relationship;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.shared.domain.BusinessDates;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 测试用的家庭：用聚合和仓储直接造家庭、成员关系和家庭账本，不走接口（家庭的接口到 F-004 的 Task 5 才有， 那之前的集成测试靠这里造成员关系，和 {@link
 * TestAccounts} 的分工一样：用例之间互不依赖，每条用例自己造数据）。
 *
 * <p>造数的每一步都包在事务里（时间从注入的 {@code Clock} 取）；家庭账本经 {@link LedgerService#createFamilyLedger} 建，
 * 预置分类也一起复制好（BR-09）。 造出来的家庭是正常状态，创建人是管理员（加入方式“创建家庭”），加进来的成员是普通成员（加入方式“接受邀请”）。
 */
@Component
public class TestFamilies {

  /** 邀请码的字符集（决策 12）：数字和大写字母，不含 0、O、1、I。 */
  private static final String CODE_CHARACTERS = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

  private static final SecureRandom RANDOM = new SecureRandom();

  private final FamilyRepository families;

  private final MemberProfileRepository memberProfiles;

  private final LedgerService ledgerService;

  private final UuidV7Generator idGenerator;

  private final TransactionTemplate transactions;

  private final Clock clock;

  TestFamilies(
      FamilyRepository families,
      MemberProfileRepository memberProfiles,
      LedgerService ledgerService,
      UuidV7Generator idGenerator,
      TransactionTemplate transactions,
      Clock clock) {
    this.families = families;
    this.memberProfiles = memberProfiles;
    this.ledgerService = ledgerService;
    this.idGenerator = idGenerator;
    this.transactions = transactions;
    this.clock = clock;
  }

  /**
   * 建一个家庭（FS-ACC-03 处理逻辑第 1、2 步，不经接口）：创建人是传入的用户，本人（管理员）的成员关系跟着建好， 头像落缺省的 {@code default}。
   *
   * @return 家庭的标识
   */
  public UUID createFamily(UUID creatorUserId, String name) {
    return transactions.execute(status -> {
      Family family =
          Family.create(
              idGenerator.next(), name, Optional.empty(), creatorUserId, Instant.now(clock));
      families.save(family);
      return family.getId();
    });
  }

  /**
   * 给家庭加一个成员（FS-ACC-04，不经接口）：管理员生成一条邀请（码 8 位、每次不同、全局没用过）， 新成员接受它。 生成邀请按两步保存（设计 1.2
   * 节末段：先作废旧邀请并刷出去，再加新的）。
   *
   * @return 新成员关系的标识
   */
  public UUID addMember(UUID familyId, UUID newMemberUserId) {
    return transactions.execute(status -> {
      Family family = families.findById(familyId).orElseThrow();
      UUID adminId =
          family.activeMemberships().stream()
              .filter(membership -> membership.getRole() == FamilyRole.ADMIN)
              .findFirst()
              .orElseThrow()
              .getUserId();
      String code = nextInvitationCode();
      Instant now = Instant.now(clock);
      family.beginInvitationIssue(adminId, now);
      families.saveAndFlush(family);
      family.completeInvitationIssue(adminId, code, now);
      family.acceptInvitation(newMemberUserId, code, now);
      families.save(family);
      return family.activeMemberships().stream()
          .filter(membership -> membership.getUserId().equals(newMemberUserId))
          .findFirst()
          .orElseThrow()
          .getId();
    });
  }

  /**
   * 建家庭账本（设计 1.4 节，不经接口）：经 {@link LedgerService#createFamilyLedger}，名称取家庭的名称， 预置分类一起复制好（BR-09）。
   *
   * @return 账本的标识
   */
  public UUID createFamilyLedger(UUID familyId, String name, UUID createdBy) {
    return ledgerService.createFamilyLedger(familyId, name, createdBy, Instant.now(clock)).id();
  }

  /**
   * 给家庭加一个成员档案（FS-ACC-06 处理逻辑第 2 步，不经接口）：聚合建好经 {@link MemberProfileRepository} 存，
   * 状态正常、关系取“其他”、没有出生日期；创建人是家庭的创建人。
   *
   * @param familyId 归属的家庭
   * @param membershipId 要绑定的成员关系，可空（造没有绑定的档案）
   * @param name 姓名
   * @return 档案的标识
   */
  public UUID addMemberProfile(UUID familyId, UUID membershipId, String name) {
    return transactions.execute(status -> {
      MemberProfile profile =
          MemberProfile.create(
              idGenerator.next(),
              familyId,
              name,
              Relationship.OTHER,
              null,
              families.findById(familyId).orElseThrow().getCreatedBy(),
              BusinessDates.today(clock),
              Instant.now(clock));
      if (membershipId != null) {
        profile.bind(membershipId, Instant.now(clock));
      }
      memberProfiles.save(profile);
      return profile.getId();
    });
  }

  /**
   * 生成一条邀请（FS-ACC-04 处理逻辑第 1、2 步，不经接口）：只生成、不接受，家庭里留下一条状态有效的邀请。 邀请的生成接口在 F-004 的 Task 8
   * 已有，但夹具不走接口，前置状态靠这里造（如 PER-I15）。 码 8 位、每次不同、全局没用过；生成按两步保存（设计 1.2 节末段：先作废旧邀请并刷出去，再加新的）。
   *
   * @param familyId 归属的家庭
   * @param actorUserId 生成邀请的管理员
   * @return 邀请的标识
   */
  public UUID issueInvitation(UUID familyId, UUID actorUserId) {
    return transactions.execute(status -> {
      Instant now = Instant.now(clock);
      Family family = families.findById(familyId).orElseThrow();
      family.beginInvitationIssue(actorUserId, now);
      families.saveAndFlush(family);
      family.completeInvitationIssue(actorUserId, nextInvitationCode(), now);
      families.save(family);
      return family.activeInvitation(now).orElseThrow().getId();
    });
  }

  /**
   * 转让管理员（FS-ACC-05 处理逻辑第 3 步，不经接口）：接任的人成为管理员、操作人成为成员。 转让的接口在 F-004 的 Task 6
   * 才有，那之前的前置状态靠这里造（FAM-I21）。
   *
   * @param familyId 归属的家庭
   * @param actorUserId 现在的管理员
   * @param successorMembershipId 接任的成员关系的标识
   */
  public void transferAdmin(UUID familyId, UUID actorUserId, UUID successorMembershipId) {
    transactions.execute(status -> {
      Family family = families.findById(familyId).orElseThrow();
      family.transferAdmin(actorUserId, successorMembershipId, Instant.now(clock));
      families.save(family);
      return null;
    });
  }

  /** 生成一个没用过的邀请码：8 位、每次不同（全局唯一，生成前的查重照决策 12）。 */
  private String nextInvitationCode() {
    StringBuilder code = new StringBuilder(8);
    do {
      code.setLength(0);
      for (int i = 0; i < 8; i++) {
        code.append(CODE_CHARACTERS.charAt(RANDOM.nextInt(CODE_CHARACTERS.length())));
      }
    } while (families.invitationCodeExists(code.toString()));
    return code.toString();
  }
}
