package io.github.cwowhappy.familyfinance.family.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyErrorCode;
import io.github.cwowhappy.familyfinance.family.domain.exception.FamilyException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.DomainException;
import io.github.cwowhappy.familyfinance.shared.domain.exception.ErrorDetail;
import io.github.cwowhappy.familyfinance.shared.domain.exception.GlobalErrorCode;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * 家庭聚合（成员关系和邀请在聚合内）。用例是 FAM-U01 到 FAM-U17，见 test-cases/家庭.md。
 *
 * <p>纯单元测试，不起框架：标识用固定的 UUID，时间用常量。 造多个成员用 {@code issueInvitation} 加 {@code
 * acceptInvitation}（每次换一个码）； 时间由调用方传入，聚合里不存时钟（全局约束的“时间”一条）。
 */
class FamilyTest {

  /** 用例里的 T0（2026-12-28 08:00 UTC，见 test-cases/家庭.md 的开头）：创建的时刻。 */
  private static final Instant T0 = Instant.parse("2026-12-28T08:00:00Z");

  private static final Instant T1 = Instant.parse("2026-12-28T09:00:00Z");

  private static final Instant T2 = Instant.parse("2026-12-28T10:00:00Z");

  private static final Instant T3 = Instant.parse("2026-12-28T11:00:00Z");

  private static final Instant T4 = Instant.parse("2026-12-28T12:00:00Z");

  private static final Instant T5 = Instant.parse("2026-12-28T13:00:00Z");

  private static final Instant T6 = Instant.parse("2026-12-28T14:00:00Z");

  private static final Instant T8 = Instant.parse("2026-12-29T08:00:00Z");

  private static final UUID FAMILY_ID = UUID.fromString("00000000-0000-0000-0000-00000000f001");

  private static final UUID ZHANG = UUID.fromString("00000000-0000-0000-0000-00000000a001");

  private static final UUID LI = UUID.fromString("00000000-0000-0000-0000-00000000a002");

  private static final UUID WANG = UUID.fromString("00000000-0000-0000-0000-00000000a003");

  private static final UUID ZHAO = UUID.fromString("00000000-0000-0000-0000-00000000a004");

  @Test
  @DisplayName("创建家庭：状态正常、创建人是本人、名称去掉首尾空白，成员关系恰好一条创建人的（FAM-U01）")
  void createBuildsFamilyAndCreatorMembership() {
    // FAM-U01（FS-ACC-03 处理逻辑第 1、2 步；ACC-R04；验收 2）
    Family family = Family.create(FAMILY_ID, " 张家 ", Optional.empty(), ZHANG, T0);

    assertThat(family.getId()).isEqualTo(FAMILY_ID);
    assertThat(family.getName()).isEqualTo("张家");
    assertThat(family.getAvatar()).isEqualTo("default");
    assertThat(family.getStatus()).isEqualTo(FamilyStatus.ACTIVE);
    assertThat(family.getCreatedBy()).isEqualTo(ZHANG);
    assertThat(family.getCreatedAt()).isEqualTo(T0);
    assertThat(family.getUpdatedAt()).isEqualTo(T0);

    // 成员关系恰好一条：用户 zhang、角色 ADMIN、状态 ACTIVE、加入方式 CREATED、加入时间 T0，离开时间和原因都为空
    List<FamilyMembership> memberships = family.memberships();
    assertThat(memberships).hasSize(1);
    FamilyMembership creator = memberships.get(0);
    assertThat(creator.getUserId()).isEqualTo(ZHANG);
    assertThat(creator.getRole()).isEqualTo(FamilyRole.ADMIN);
    assertThat(creator.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
    assertThat(creator.getJoinMethod()).isEqualTo(JoinMethod.CREATED);
    assertThat(creator.getJoinedAt()).isEqualTo(T0);
    assertThat(creator.getLeftAt()).isEmpty();
    assertThat(creator.getLeftReason()).isEmpty();
    // 没有邀请；activeMemberships 里的也是这一条
    assertThat(family.activeInvitation(T0)).isEmpty();
    assertThat(family.activeMemberships())
        .extracting(FamilyMembership::getId)
        .containsExactly(creator.getId());
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("namesThatViolateTheRules")
  @DisplayName("创建时名称空、只有空白、太短、超长都被拦下，带名称的明细，不构造出对象（FAM-U02）")
  void createRejectsInvalidNames(String description, String name, String detailCode) {
    // FAM-U02（FS-ACC-03 输入字段；验收 1）：每行只违反一条，异常里带“名称”和明细
    assertThatThrownBy(() -> Family.create(FAMILY_ID, name, Optional.empty(), ZHANG, T0))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown -> {
              assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED);
              assertThat(thrown.getMessage()).contains("名称");
              assertThat(thrown.getDetails())
                  .extracting(ErrorDetail::field, ErrorDetail::code)
                  .containsExactly(Tuple.tuple("name", detailCode));
            });
  }

  static Stream<Arguments> namesThatViolateTheRules() {
    return Stream.of(
        arguments("名称空", "", "NOT_BLANK"),
        arguments("名称只有空白", "   ", "NOT_BLANK"),
        arguments("名称 1 个字", "家", "SIZE"),
        arguments("名称 21 个字", "家".repeat(21), "SIZE"));
  }

  @Test
  @DisplayName("修改家庭：名称和头像变了、修改时间是 T1；不合法的输入和对已解散家庭都拦下（FAM-U03）")
  void changeUpdatesFieldsAndRejectsInvalidOnes() {
    // FAM-U03（FS-ACC-03 输入字段；验收 1；补充说明第 3 条）
    Family family = create();
    UUID creatorMembershipId = family.activeMemberships().get(0).getId();

    family.change(" 新名字 ", Optional.of("home"), T1);

    assertThat(family.getName()).isEqualTo("新名字");
    assertThat(family.getAvatar()).isEqualTo("home");
    assertThat(family.getUpdatedAt()).isEqualTo(T1);
    assertThat(family.getCreatedAt()).isEqualTo(T0);
    assertThat(family.getStatus()).isEqualTo(FamilyStatus.ACTIVE);
    assertThat(family.getCreatedBy()).isEqualTo(ZHANG);
    assertThat(family.activeMemberships())
        .extracting(FamilyMembership::getId)
        .containsExactly(creatorMembershipId);

    // 不带头像：落缺省的 default
    family.change("又一个名字", Optional.empty(), T1.plusSeconds(60));
    assertThat(family.getAvatar()).isEqualTo("default");

    // 名称太短：抛异常，对象不变（失败这次传一个更晚的时刻，修改时间若被先改后校验就拦得住）
    assertThatThrownBy(() -> family.change("短", Optional.empty(), T1.plusSeconds(120)))
        .isInstanceOfSatisfying(
            DomainException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(GlobalErrorCode.VALIDATION_FAILED));
    assertThat(family.getName()).isEqualTo("又一个名字");
    assertThat(family.getUpdatedAt()).isEqualTo(T1.plusSeconds(60));

    // 已解散的家庭：不能再改
    family.dissolve(ZHANG, T2);
    assertThatThrownBy(() -> family.change("再改一次", Optional.empty(), T3))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_NOT_A_MEMBER));
    assertThat(family.getName()).isEqualTo("又一个名字");
    assertThat(family.getStatus()).isEqualTo(FamilyStatus.DISSOLVED);
  }

  @Test
  @DisplayName("取状态正常的成员关系：在的返回，已退出和不在的抛 ACC_NOT_A_MEMBER（FAM-U04）")
  void requireActiveMembershipReturnsActiveOneOnly() {
    // FAM-U04（设计 1.2 节）：li 加入后退出，wang 从来没加入过
    Family family = create();
    joinAndLeave(family, LI, "AAA00001", T1, T2);

    assertThat(family.requireActiveMembership(ZHANG).getUserId()).isEqualTo(ZHANG);
    assertThatThrownBy(() -> family.requireActiveMembership(LI))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_NOT_A_MEMBER));
    assertThatThrownBy(() -> family.requireActiveMembership(WANG))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_NOT_A_MEMBER));
  }

  @Test
  @DisplayName("生成邀请：旧的作废（修改时间 T1）、新的有效（有效期至 T1 加 7 天），有效的恰好一条（FAM-U05）")
  void issueInvitationInvalidatesOldAndAddsNew() {
    // FAM-U05（FS-ACC-04 处理逻辑第 1、2 步；ACC-R02；验收 7、8）
    Family family = create();
    family.issueInvitation(ZHANG, "AAAAAAAA", T0);

    family.issueInvitation(ZHANG, "ABCDEFGH", T1);

    Invitation invalidated = invitationWithCode(family, "AAAAAAAA");
    assertThat(invalidated.getStatus()).isEqualTo(InvitationStatus.INVALID);
    assertThat(invalidated.getUpdatedAt()).isEqualTo(T1);

    Invitation issued = family.activeInvitation(T1).orElseThrow();
    assertThat(issued.getCode()).isEqualTo("ABCDEFGH");
    assertThat(issued.getStatus()).isEqualTo(InvitationStatus.ACTIVE);
    assertThat(issued.getCreatedBy()).isEqualTo(ZHANG);
    assertThat(issued.getExpiresAt()).isEqualTo(T1.plusSeconds(7 * 24 * 3600));
    assertThat(issued.getUsedBy()).isEmpty();
    // 家庭里状态有效的邀请恰好一条
    assertThat(family.invitations())
        .extracting(Invitation::getStatus, Invitation::getCode)
        .containsExactlyInAnyOrder(
            Tuple.tuple(InvitationStatus.INVALID, "AAAAAAAA"),
            Tuple.tuple(InvitationStatus.ACTIVE, "ABCDEFGH"));
  }

  @Test
  @DisplayName("生成邀请的权限和上限：成员调抛 ACC_ADMIN_REQUIRED；满 10 人的家庭抛 ACC_MEMBER_LIMIT_EXCEEDED（FAM-U06）")
  void issueInvitationRequiresAdminAndCountsMembers() {
    // FAM-U06（验收 10、11）：第一条是权限（成员不是管理员），第二条是人数
    Family family = create();
    join(family, LI, "AAA00001", T1);
    int invitationsBefore = family.invitations().size();

    assertThatThrownBy(() -> family.issueInvitation(LI, "AAA00009", T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_ADMIN_REQUIRED));
    // 没有新邀请（li 加入用掉的那条不算新增），也没有有效的
    assertThat(family.invitations()).hasSize(invitationsBefore);
    assertThat(family.activeInvitation(T2)).isEmpty();

    Family full = create();
    for (int i = 1; i <= 9; i++) {
      join(full, UUID.randomUUID(), "BBB%05d".formatted(i), T0.plusSeconds(i));
    }
    assertThat(full.activeMemberships()).hasSize(10);

    assertThatThrownBy(() -> full.issueInvitation(ZHANG, "BBB00099", T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_MEMBER_LIMIT_EXCEEDED));
    // 没有新邀请（full 的邀请是刚才成员加入用掉的那些），也没有有效的
    assertThat(full.invitations()).hasSize(9);
    assertThat(full.activeInvitation(T2)).isEmpty();
  }

  @Test
  @DisplayName("生成邀请分两步的第一步：核对管理员和人数、作废现有的有效邀请，还没有加新的（两步保存，设计 1.2 节）")
  void beginInvitationIssueChecksAndInvalidatesOnly() {
    // 两步保存的第一半（设计 1.2 节末段）：作废在先，应用服务在它之后 saveAndFlush，再加新的
    Family family = create();
    family.issueInvitation(ZHANG, "AAAAAAAA", T0);

    family.beginInvitationIssue(ZHANG, T1);

    assertThat(invitationWithCode(family, "AAAAAAAA").getStatus())
        .isEqualTo(InvitationStatus.INVALID);
    assertThat(invitationWithCode(family, "AAAAAAAA").getUpdatedAt()).isEqualTo(T1);
    assertThat(family.activeInvitation(T1)).as("还没有加新的").isEmpty();

    // 权限和人数的核对在第一步：成员调抛 ACC_ADMIN_REQUIRED，满 10 人抛 ACC_MEMBER_LIMIT_EXCEEDED
    join(family, LI, "AAA00001", T1);
    assertThatThrownBy(() -> family.beginInvitationIssue(LI, T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_ADMIN_REQUIRED));
    Family full = create();
    for (int i = 1; i <= 9; i++) {
      join(full, UUID.randomUUID(), "BBB%05d".formatted(i), T0.plusSeconds(i));
    }
    assertThatThrownBy(() -> full.beginInvitationIssue(ZHANG, T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_MEMBER_LIMIT_EXCEEDED));
    assertThat(full.activeInvitation(T2)).isEmpty();
  }

  @Test
  @DisplayName("生成邀请分两步的第二步：挂上一条有效的邀请，有效期 7 天（两步保存，设计 1.2 节）")
  void completeInvitationIssueAddsOneActiveInvitation() {
    // 两步保存的第二半（设计 1.2 节末段）：第一步把作废刷出去之后再调它加新的
    Family family = create();
    family.beginInvitationIssue(ZHANG, T0);
    family.completeInvitationIssue(ZHANG, "ABCDEFGH", T0);

    Invitation issued = family.activeInvitation(T0).orElseThrow();
    assertThat(issued.getCode()).isEqualTo("ABCDEFGH");
    assertThat(issued.getStatus()).isEqualTo(InvitationStatus.ACTIVE);
    assertThat(issued.getCreatedBy()).isEqualTo(ZHANG);
    assertThat(issued.getExpiresAt()).isEqualTo(T0.plusSeconds(7 * 24 * 3600));
    assertThat(family.invitations()).hasSize(1);
  }

  @Test
  @DisplayName("接受邀请：邀请变为已使用、记下使用人，多一条成员关系（成员、正常、接受邀请）（FAM-U07）")
  void acceptInvitationMarksUsedAndAddsMembership() {
    // FAM-U07（FS-ACC-04 处理逻辑第 7 步；输出结果；验收 19）
    Family family = create();
    family.issueInvitation(ZHANG, "ABCDEFGH", T0);

    family.acceptInvitation(LI, "ABCDEFGH", T2);

    Invitation accepted = invitationWithCode(family, "ABCDEFGH");
    assertThat(accepted.getStatus()).isEqualTo(InvitationStatus.USED);
    assertThat(accepted.getUsedBy()).contains(LI);
    FamilyMembership membership = family.requireActiveMembership(LI);
    assertThat(membership.getRole()).isEqualTo(FamilyRole.MEMBER);
    assertThat(membership.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
    assertThat(membership.getJoinMethod()).isEqualTo(JoinMethod.INVITED);
    assertThat(membership.getJoinedAt()).isEqualTo(T2);
  }

  @Test
  @DisplayName("接受邀请：码不存在、已失效、已过期都抛 ACC_INVITATION_INVALID，过期的不改状态、对象不变（FAM-U08 前三行）")
  void acceptInvitationRejectsUnknownInvalidatedAndExpiredCodes() {
    // FAM-U08（FS-ACC-04 异常第 1 到 3 条；验收 17、18）：AAAA 已失效、BBBB 有效期至 T1 加 7 天
    Family family = create();
    family.issueInvitation(ZHANG, "AAAAAAAA", T0);
    family.issueInvitation(ZHANG, "BBBBBBBB", T1);
    Instant expiredAt = T1.plusSeconds(7 * 24 * 3600);
    int membershipsBefore = family.memberships().size();

    // 码不存在
    assertThatThrownBy(() -> family.acceptInvitation(WANG, "CCCCCCCC", T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_INVITATION_INVALID));
    // 码是已失效的那条
    assertThatThrownBy(() -> family.acceptInvitation(WANG, "AAAAAAAA", T2))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_INVITATION_INVALID));
    // 码是有效的但过了有效期（过期不改状态，按无效处理）
    assertThatThrownBy(() -> family.acceptInvitation(WANG, "BBBBBBBB", expiredAt.plusSeconds(1)))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_INVITATION_INVALID));

    // 对象都不变：BBBB 的状态还是 ACTIVE（过期不改状态）、修改时间还是 T1，成员关系没有多
    Invitation expired = invitationWithCode(family, "BBBBBBBB");
    assertThat(expired.getStatus()).isEqualTo(InvitationStatus.ACTIVE);
    assertThat(expired.getUpdatedAt()).isEqualTo(T1);
    assertThat(invitationWithCode(family, "AAAAAAAA").getStatus())
        .isEqualTo(InvitationStatus.INVALID);
    assertThat(family.memberships()).hasSize(membershipsBefore);
    // 有效期至那刻还算数（不早于 now），过了才算没有
    assertThat(family.activeInvitation(expiredAt)).isPresent();
    assertThat(family.activeInvitation(expiredAt.plusSeconds(1))).isEmpty();
  }

  @Test
  @DisplayName("接受邀请：已是状态正常的成员再接受抛 ACC_ALREADY_MEMBER，对象不变（FAM-U08 第四行）")
  void acceptInvitationRejectsActiveMember() {
    // FAM-U08（FS-ACC-04 异常第 2 条）：li 已经是状态正常的成员
    Family family = create();
    join(family, LI, "AAA00001", T1);
    family.issueInvitation(ZHANG, "ABCDEFGH", T2);
    int membershipsBefore = family.memberships().size();

    assertThatThrownBy(() -> family.acceptInvitation(LI, "ABCDEFGH", T3))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_ALREADY_MEMBER));

    // 对象不变：邀请还是有效，成员关系没有多
    assertThat(family.activeInvitation(T3)).map(Invitation::getCode).contains("ABCDEFGH");
    assertThat(family.memberships()).hasSize(membershipsBefore);
  }

  @Test
  @DisplayName("接受邀请：满 10 人的家庭抛 ACC_MEMBER_LIMIT_EXCEEDED，对象不变（FAM-U08 第五行）")
  void acceptInvitationRejectsWhenFamilyIsFull() {
    // FAM-U08（验收 18）：满员的家庭还挂着一条有效邀请——这个前置状态用公开方法造不出来
    // （第 10 个成员一加入，最后一条邀请就变成已使用），用聚合里包内可见的测试辅助挂一条
    Family full = create();
    for (int i = 1; i <= 9; i++) {
      join(full, UUID.randomUUID(), "BBB%05d".formatted(i), T0.plusSeconds(i));
    }
    full.attachInvitationForTesting(UUID.randomUUID(), "BBB00099", ZHANG, T0);
    int membershipsBefore = full.memberships().size();

    assertThatThrownBy(() -> full.acceptInvitation(WANG, "BBB00099", T1))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_MEMBER_LIMIT_EXCEEDED));

    // 对象不变：邀请还是有效，成员关系没有多
    assertThat(full.activeInvitation(T1)).map(Invitation::getCode).contains("BBB00099");
    assertThat(full.memberships()).hasSize(membershipsBefore);
  }

  @Test
  @DisplayName("转让管理员：接任的升 ADMIN、操作人降 MEMBER，两条的修改时间是 T3；邀请随之失效（FAM-U09）")
  void transferAdminSwapsRolesAndInvalidatesInvitation() {
    // FAM-U09（FS-ACC-05 处理逻辑第 3 步；补充说明第 12 条；验收 12、22）
    Family family = create();
    FamilyMembership membershipOfLi = join(family, LI, "AAA00001", T1);
    family.issueInvitation(ZHANG, "AAAAAAAA", T2);
    FamilyMembership membershipOfZhang = family.requireActiveMembership(ZHANG);

    family.transferAdmin(ZHANG, membershipOfLi.getId(), T3);

    assertThat(membershipOfLi.getRole()).isEqualTo(FamilyRole.ADMIN);
    assertThat(membershipOfLi.getUpdatedAt()).isEqualTo(T3);
    assertThat(membershipOfZhang.getRole()).isEqualTo(FamilyRole.MEMBER);
    assertThat(membershipOfZhang.getUpdatedAt()).isEqualTo(T3);
    // 状态正常的成员里管理员恰好一位；那条邀请变为 INVALID（生成它的管理员不再是管理员）
    List<FamilyMembership> active = family.activeMemberships();
    assertThat(active).filteredOn(m -> m.getRole() == FamilyRole.ADMIN).hasSize(1);
    assertThat(invitationWithCode(family, "AAAAAAAA").getStatus())
        .isEqualTo(InvitationStatus.INVALID);
  }

  @Test
  @DisplayName("转让管理员：只有自己一位成员时抛 ACC_ADMIN_TRANSFER_LAST_MEMBER（FAM-U10 第一行）")
  void transferAdminRejectsWhenNoOtherMember() {
    // FAM-U10（FS-ACC-05 异常第 1 条；验收 21）
    Family family = create();
    FamilyMembership membershipOfZhang = family.requireActiveMembership(ZHANG);

    assertThatThrownBy(() -> family.transferAdmin(ZHANG, membershipOfZhang.getId(), T3))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_ADMIN_TRANSFER_LAST_MEMBER));
    assertThat(membershipOfZhang.getRole()).isEqualTo(FamilyRole.ADMIN);
  }

  @Test
  @DisplayName(
      "转让管理员：接任的不是这个家庭里状态正常的成员（不存在、已退出、是自己）都抛 ACC_ADMIN_TRANSFER_TARGET_INVALID（FAM-U10 中间三行）")
  void transferAdminRejectsInvalidTargets() {
    // FAM-U10（验收 23）：已退出的和自己的都拦下——接口层在调聚合之前就按 404 拦下，这里是聚合的第二道保险
    Family family = create();
    join(family, LI, "AAA00001", T1);
    FamilyMembership membershipOfWang = join(family, WANG, "AAA00002", T2);
    family.leave(WANG, T3);
    FamilyMembership membershipOfZhang = family.requireActiveMembership(ZHANG);

    // 不存在的成员关系
    assertThatThrownBy(() -> family.transferAdmin(ZHANG, UUID.randomUUID(), T3))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_ADMIN_TRANSFER_TARGET_INVALID));
    // 已退出的成员关系
    assertThatThrownBy(() -> family.transferAdmin(ZHANG, membershipOfWang.getId(), T3))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_ADMIN_TRANSFER_TARGET_INVALID));
    // 接任的是管理员自己
    assertThatThrownBy(() -> family.transferAdmin(ZHANG, membershipOfZhang.getId(), T3))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_ADMIN_TRANSFER_TARGET_INVALID));

    // 角色都不变
    assertThat(membershipOfZhang.getRole()).isEqualTo(FamilyRole.ADMIN);
    assertThat(family.requireActiveMembership(LI).getRole()).isEqualTo(FamilyRole.MEMBER);
  }

  @Test
  @DisplayName("转让管理员：不是管理员的成员调抛 ACC_ADMIN_REQUIRED，角色都不变（FAM-U10 最后一行）")
  void transferAdminRequiresAdmin() {
    // FAM-U10（FS-ACC-05 角色权限；验收 21）
    Family family = create();
    FamilyMembership membershipOfLi = join(family, LI, "AAA00001", T1);
    FamilyMembership membershipOfZhang = family.requireActiveMembership(ZHANG);

    assertThatThrownBy(() -> family.transferAdmin(LI, membershipOfLi.getId(), T3))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_ADMIN_REQUIRED));
    assertThat(membershipOfZhang.getRole()).isEqualTo(FamilyRole.ADMIN);
    assertThat(membershipOfLi.getRole()).isEqualTo(FamilyRole.MEMBER);
  }

  @Test
  @DisplayName("移除成员：目标变为已移除（被移除、离开时间 T4），有效邀请随之失效（FAM-U11）")
  void removeMemberMarksRemovedAndInvalidatesInvitation() {
    // FAM-U11（FS-ACC-08 处理逻辑第 2 步；验收 48、49）
    Family family = create();
    FamilyMembership membershipOfLi = join(family, LI, "AAA00001", T1);
    family.issueInvitation(ZHANG, "AAAAAAAA", T2);

    family.removeMember(ZHANG, membershipOfLi.getId(), T4);

    assertThat(membershipOfLi.getStatus()).isEqualTo(MembershipStatus.REMOVED);
    assertThat(membershipOfLi.getLeftAt()).contains(T4);
    assertThat(membershipOfLi.getLeftReason()).contains(LeaveReason.REMOVED);
    assertThat(family.activeMemberships())
        .extracting(FamilyMembership::getUserId)
        .containsExactly(ZHANG);
    assertThat(invitationWithCode(family, "AAAAAAAA").getStatus())
        .isEqualTo(InvitationStatus.INVALID);
  }

  @Test
  @DisplayName(
      "移除成员的次序：不是管理员抛 ACC_ADMIN_REQUIRED；管理员自己抛 ACC_ADMIN_CANNOT_BE_REMOVED；已退出的目标抛 ACC_NOT_A_MEMBER（FAM-U12）")
  void removeMemberChecksInOrder() {
    // FAM-U12（FS-ACC-08 角色权限、异常第 2 条；验收 48）：已退出的目标接口层先按 404 拦下，这里是聚合的第二道保险
    Family family = create();
    FamilyMembership membershipOfLi = join(family, LI, "AAA00001", T1);
    FamilyMembership membershipOfWang = join(family, WANG, "AAA00002", T2);
    family.leave(WANG, T3);
    FamilyMembership membershipOfZhang = family.requireActiveMembership(ZHANG);

    // 成员（不是管理员）调
    assertThatThrownBy(() -> family.removeMember(LI, membershipOfWang.getId(), T4))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_ADMIN_REQUIRED));
    // 管理员移除自己
    assertThatThrownBy(() -> family.removeMember(ZHANG, membershipOfZhang.getId(), T4))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_ADMIN_CANNOT_BE_REMOVED));
    // 目标是已退出的成员关系（不是状态正常的成员）
    assertThatThrownBy(() -> family.removeMember(ZHANG, membershipOfWang.getId(), T4))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_NOT_A_MEMBER));

    // 对象不变
    assertThat(membershipOfZhang.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
    assertThat(membershipOfLi.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
    assertThat(membershipOfWang.getStatus()).isEqualTo(MembershipStatus.LEFT);
  }

  @Test
  @DisplayName("退出：成员变为已退出（主动退出、离开时间 T4）；再退出抛 ACC_NOT_A_MEMBER；管理员不能退出；邀请不作废（FAM-U13）")
  void leaveMarksLeftAndDoesNotInvalidateInvitation() {
    // FAM-U13（FS-ACC-08 处理逻辑第 1 步；BR-04；验收 46、47）
    Family family = create();
    FamilyMembership membershipOfLi = join(family, LI, "AAA00001", T1);
    family.issueInvitation(ZHANG, "AAAAAAAA", T2);
    FamilyMembership membershipOfZhang = family.requireActiveMembership(ZHANG);

    family.leave(LI, T4);

    assertThat(membershipOfLi.getStatus()).isEqualTo(MembershipStatus.LEFT);
    assertThat(membershipOfLi.getLeftReason()).contains(LeaveReason.VOLUNTARY);
    assertThat(membershipOfLi.getLeftAt()).contains(T4);

    // 再退出：已经不是成员
    assertThatThrownBy(() -> family.leave(LI, T5))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_NOT_A_MEMBER));
    // 管理员不能退出
    assertThatThrownBy(() -> family.leave(ZHANG, T5))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode())
                    .isEqualTo(FamilyErrorCode.ACC_ADMIN_CANNOT_LEAVE));
    // 主动退出不作废邀请
    assertThat(family.activeInvitation(T5)).map(Invitation::getCode).contains("AAAAAAAA");
    assertThat(membershipOfZhang.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
  }

  @Test
  @DisplayName("解散：家庭 DISSOLVED，状态正常的成员全部已移除（家庭解散）、已退出的不变，有效邀请失效、已使用的不变（FAM-U14）")
  void dissolveEndsFamilyMembershipsAndInvitation() {
    // FAM-U14（FS-ACC-09 处理逻辑第 2 到 4 步；验收 55）：三个人各用一条邀请加入（三条已使用的），zhao 加入后退出
    Family family = create();
    FamilyMembership membershipOfZhang = family.requireActiveMembership(ZHANG);
    FamilyMembership membershipOfLi = join(family, LI, "AAA00001", T1);
    FamilyMembership membershipOfWang = join(family, WANG, "AAA00002", T2);
    FamilyMembership membershipOfZhao = join(family, ZHAO, "AAA00003", T3);
    family.leave(ZHAO, T4);
    family.issueInvitation(ZHANG, "AAAAAAAA", T5);
    Instant dissolveAt = T5.plusSeconds(3600);

    family.dissolve(ZHANG, dissolveAt);

    assertThat(family.getStatus()).isEqualTo(FamilyStatus.DISSOLVED);
    assertThat(family.getUpdatedAt()).isEqualTo(dissolveAt);
    // zhang、li、wang 都是 REMOVED、离开原因 DISSOLVED、离开时间 dissolveAt；zhao 的记录不变
    assertThat(membershipOfZhang.getStatus()).isEqualTo(MembershipStatus.REMOVED);
    assertThat(membershipOfZhang.getLeftReason()).contains(LeaveReason.DISSOLVED);
    assertThat(membershipOfZhang.getLeftAt()).contains(dissolveAt);
    assertThat(membershipOfLi.getStatus()).isEqualTo(MembershipStatus.REMOVED);
    assertThat(membershipOfLi.getLeftReason()).contains(LeaveReason.DISSOLVED);
    assertThat(membershipOfWang.getStatus()).isEqualTo(MembershipStatus.REMOVED);
    assertThat(membershipOfWang.getLeftReason()).contains(LeaveReason.DISSOLVED);
    assertThat(membershipOfZhao.getStatus()).isEqualTo(MembershipStatus.LEFT);
    assertThat(membershipOfZhao.getLeftReason()).contains(LeaveReason.VOLUNTARY);
    assertThat(membershipOfZhao.getLeftAt()).contains(T4);
    // 有效邀请变 INVALID，已使用的不变
    assertThat(invitationWithCode(family, "AAAAAAAA").getStatus())
        .isEqualTo(InvitationStatus.INVALID);
    assertThat(invitationWithCode(family, "AAA00001").getStatus()).isEqualTo(InvitationStatus.USED);
    assertThat(invitationWithCode(family, "AAA00002").getStatus()).isEqualTo(InvitationStatus.USED);
    assertThat(family.activeMemberships()).isEmpty();
  }

  @Test
  @DisplayName("解散：不是管理员的成员调抛 ACC_ADMIN_REQUIRED，对象不变（FAM-U15）")
  void dissolveRequiresAdmin() {
    // FAM-U15（验收 57）
    Family family = create();
    join(family, LI, "AAA00001", T1);

    assertThatThrownBy(() -> family.dissolve(LI, T6))
        .isInstanceOfSatisfying(
            FamilyException.class,
            thrown ->
                assertThat(thrown.getErrorCode()).isEqualTo(FamilyErrorCode.ACC_ADMIN_REQUIRED));
    assertThat(family.getStatus()).isEqualTo(FamilyStatus.ACTIVE);
    assertThat(family.requireActiveMembership(LI).getStatus()).isEqualTo(MembershipStatus.ACTIVE);
    assertThat(family.activeMemberships()).hasSize(2);
  }

  @Test
  @DisplayName("查询：成员按加入时间排；过期的有效邀请算没有、没过期时有（FAM-U16）")
  void activeMembershipsAreSortedByJoinedAtAndExpiredInvitationIsAbsent() {
    // FAM-U16（设计 1.2 节；验收 9）
    Family family = Family.create(FAMILY_ID, "张家", Optional.empty(), ZHANG, T0);
    join(family, LI, "AAA00001", T1);
    join(family, WANG, "AAA00002", T2);
    family.issueInvitation(ZHANG, "AAAAAAAA", T3);
    Instant expiresAt = T3.plusSeconds(7 * 24 * 3600);
    Instant t6 = T3.plusSeconds(3600); // 有效期之内
    Instant t7 = expiresAt.plusSeconds(3600); // 有效期之外

    assertThat(family.activeMemberships())
        .extracting(FamilyMembership::getUserId, FamilyMembership::getJoinedAt)
        .containsExactly(Tuple.tuple(ZHANG, T0), Tuple.tuple(LI, T1), Tuple.tuple(WANG, T2));
    assertThat(family.activeInvitation(t7)).isEmpty();
    assertThat(family.activeInvitation(t6)).map(Invitation::getCode).contains("AAAAAAAA");
  }

  @Test
  @DisplayName("再次加入：新增一条状态正常的成员关系，原来的已退出记录还在（FAM-U17）")
  void rejoiningAddsNewMembershipRecord() {
    // FAM-U17（设计 1.2 节；补充说明第 17 条；验收 53）
    Family family = create();
    FamilyMembership membershipOfLi = join(family, LI, "AAA00001", T1);
    family.leave(LI, T2);

    family.issueInvitation(ZHANG, "ABCDEFGH", T3);
    family.acceptInvitation(LI, "ABCDEFGH", T8);

    // 家庭里 li 状态正常的恰好一条，原来的 LEFT 记录还在
    List<FamilyMembership> membershipsOfLi =
        family.memberships().stream().filter(m -> m.getUserId().equals(LI)).toList();
    assertThat(membershipsOfLi).hasSize(2);
    assertThat(membershipsOfLi)
        .filteredOn(m -> m.getStatus() == MembershipStatus.ACTIVE)
        .hasSize(1);
    assertThat(membershipsOfLi)
        .filteredOn(m -> m.getStatus() == MembershipStatus.LEFT)
        .containsOnly(membershipOfLi);
    assertThat(family.activeMemberships()).filteredOn(m -> m.getUserId().equals(LI)).hasSize(1);
  }

  /** 建一个“张家”：创建人是 zhang，头像用缺省的。 */
  private static Family create() {
    return Family.create(FAMILY_ID, "张家", Optional.empty(), ZHANG, T0);
  }

  /** 让一个用户经邀请加入：管理员生成一条新邀请（码要换一个），这个人接受它。返回那条成员关系。 */
  private static FamilyMembership join(Family family, UUID userId, String code, Instant now) {
    family.issueInvitation(ZHANG, code, now);
    family.acceptInvitation(userId, code, now);
    return family.requireActiveMembership(userId);
  }

  /** 加入之后退出（主动退出）。 */
  private static void joinAndLeave(
      Family family, UUID userId, String code, Instant joinedAt, Instant leftAt) {
    join(family, userId, code, joinedAt);
    family.leave(userId, leftAt);
  }

  /** 按码找邀请（断言用）。 */
  private static Invitation invitationWithCode(Family family, String code) {
    return family.invitations().stream()
        .filter(invitation -> invitation.getCode().equals(code))
        .findFirst()
        .orElseThrow();
  }
}
