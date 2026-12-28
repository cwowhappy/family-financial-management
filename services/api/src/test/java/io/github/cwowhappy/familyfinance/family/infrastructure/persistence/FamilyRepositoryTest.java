package io.github.cwowhappy.familyfinance.family.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import io.github.cwowhappy.familyfinance.family.domain.Family;
import io.github.cwowhappy.familyfinance.family.domain.FamilyMembership;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRepository;
import io.github.cwowhappy.familyfinance.family.domain.FamilyRole;
import io.github.cwowhappy.familyfinance.family.domain.FamilyStatus;
import io.github.cwowhappy.familyfinance.family.domain.JoinMethod;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfile;
import io.github.cwowhappy.familyfinance.family.domain.MemberProfileRepository;
import io.github.cwowhappy.familyfinance.family.domain.MembershipStatus;
import io.github.cwowhappy.familyfinance.family.domain.ProfileStatus;
import io.github.cwowhappy.familyfinance.family.domain.Relationship;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 家庭和成员档案的仓储在真实的表上走一遍。用例是 FAM-D14（设计 1.2 节；GR-18）和 PROF-I02 的数据层一段， 见 test-cases/家庭.md 和
 * test-cases/成员档案.md。
 *
 * <p>保存一个有 3 条成员关系、2 条邀请的家庭再读出来，各字段一致；一个档案保存再读出来； {@code findActiveMembershipOf}
 * 是成员时返回家庭的标识和角色、不是成员时为空。 服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class FamilyRepositoryTest extends AbstractIntegrationTest {

  @Autowired private FamilyRepository familyRepository;

  @Autowired private MemberProfileRepository memberProfileRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  /**
   * 取当前时间用的时钟，照应用里的做法截断到微秒（{@code config/DomainConfig}）：时间由调用方传给聚合， 直接用 {@code Instant.now()}
   * 的话带着纳秒的时间（Linux 的系统时钟就是这样）写进数据库会被舍入， 读出来就和保存时不一致。
   */
  @Autowired private Clock clock;

  /** 成员档案的“今天”（判出生日期用），固定一个日期（聚合的单元测试也一样传固定的日期）。 */
  private static final LocalDate TODAY = LocalDate.parse("2026-12-28");

  /** 邀请码的字符集（ck_invitations_code：数字 2-9、大写字母，不含 0、O、1、I），测试用它造互不相同的码。 */
  private static final String CODE_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ";

  @Test
  @DisplayName("保存一个有 3 条成员关系、2 条邀请的家庭再读出来，各字段一致（FAM-D14）")
  void repositoryRoundTripsFamilyWithMembershipsAndInvitations() {
    // FAM-D14（设计 1.2 节；GR-18）：成员关系、邀请、家庭的创建人和成员都是真实的用户（外键要求）
    UUID zhang = newUser();
    UUID li = newUser();
    UUID wang = newUser();
    Instant now = Instant.now(clock);
    // 邀请码全局唯一（ux_invitations_code），每个用例随机造，互不相等也和别的用例不撞
    String codeOfLi = randomCode();
    String codeOfWang = randomCode();
    Family family = Family.create(UUID.randomUUID(), " 张家 ", Optional.of("home"), zhang, now);
    // 两个成员经邀请加入（两条邀请都用掉），3 条成员关系、2 条邀请
    family.issueInvitation(zhang, codeOfLi, now);
    family.acceptInvitation(li, codeOfLi, now);
    family.issueInvitation(zhang, codeOfWang, now);
    family.acceptInvitation(wang, codeOfWang, now);

    familyRepository.save(family);

    Family loaded = familyRepository.findById(family.getId()).orElseThrow();
    assertThat(loaded.getId()).isEqualTo(family.getId());
    assertThat(loaded.getName()).isEqualTo("张家");
    assertThat(loaded.getAvatar()).isEqualTo("home");
    assertThat(loaded.getStatus()).isEqualTo(FamilyStatus.ACTIVE);
    assertThat(loaded.getCreatedBy()).isEqualTo(zhang);
    assertThat(loaded.getCreatedAt()).isEqualTo(now);
    assertThat(loaded.getUpdatedAt()).isEqualTo(now);
    assertThat(loaded.isNew()).isFalse();

    // 三条成员关系（创建人的管理员、两个接受邀请的成员），字段和保存时一致
    List<FamilyMembership> memberships = loaded.activeMemberships();
    assertThat(memberships).hasSize(3);
    assertThat(memberships)
        .extracting(
            FamilyMembership::getUserId,
            FamilyMembership::getRole,
            FamilyMembership::getStatus,
            FamilyMembership::getJoinMethod,
            FamilyMembership::getJoinedAt,
            FamilyMembership::getLeftAt,
            FamilyMembership::getLeftReason)
        .containsExactlyInAnyOrder(
            tuple(
                zhang,
                FamilyRole.ADMIN,
                MembershipStatus.ACTIVE,
                JoinMethod.CREATED,
                now,
                Optional.empty(),
                Optional.empty()),
            tuple(
                li,
                FamilyRole.MEMBER,
                MembershipStatus.ACTIVE,
                JoinMethod.INVITED,
                now,
                Optional.empty(),
                Optional.empty()),
            tuple(
                wang,
                FamilyRole.MEMBER,
                MembershipStatus.ACTIVE,
                JoinMethod.INVITED,
                now,
                Optional.empty(),
                Optional.empty()));
    // 两条邀请都用掉了（码、状态、使用人、创建人落库一致）：已使用的邀请不出现在 activeInvitation 里，
    // 逐行的核对走数据库（聚合内部的实体不对外）
    assertThat(loaded.activeInvitation(now)).isEmpty();
    List<Map<String, Object>> rows =
        jdbcTemplate.queryForList(
            "SELECT code, status, created_by::text, used_by::text"
                + " FROM invitations WHERE family_id = ?::uuid ORDER BY code",
            family.getId().toString());
    assertThat(rows).hasSize(2);
    assertThat(rows)
        .extracting(
            row -> row.get("code"),
            row -> row.get("status"),
            row -> row.get("used_by"),
            row -> row.get("created_by"))
        .containsExactlyInAnyOrder(
            tuple(codeOfWang, "USED", wang.toString(), zhang.toString()),
            tuple(codeOfLi, "USED", li.toString(), zhang.toString()));

    // 保存过的聚合再保存走更新（merge）：改的名和修改时间落库
    loaded.change("李家", Optional.empty(), now.plusSeconds(60));
    familyRepository.save(loaded);
    Family reloaded = familyRepository.findById(family.getId()).orElseThrow();
    assertThat(reloaded.getName()).isEqualTo("李家");
    assertThat(reloaded.getAvatar()).isEqualTo("default");
    assertThat(reloaded.getUpdatedAt()).isEqualTo(now.plusSeconds(60));
  }

  @Test
  @DisplayName("一个档案保存再读出来，各字段一致（FAM-D14）")
  void repositoryRoundTripsMemberProfile() {
    // FAM-D14（设计 1.3 节）：家庭和创建人是真实的用户（外键要求）
    UUID createdBy = newUser();
    UUID familyId = newFamily(createdBy);
    Instant now = Instant.now(clock);

    MemberProfile profile =
        MemberProfile.create(
            UUID.randomUUID(),
            familyId,
            " 小张 ",
            Relationship.CHILD,
            LocalDate.parse("2018-05-06"),
            createdBy,
            TODAY,
            now);
    memberProfileRepository.save(profile);

    MemberProfile loaded = memberProfileRepository.findById(profile.getId()).orElseThrow();
    assertThat(loaded.getId()).isEqualTo(profile.getId());
    assertThat(loaded.getFamilyId()).isEqualTo(familyId);
    assertThat(loaded.getName()).isEqualTo("小张");
    assertThat(loaded.getRelationship()).isEqualTo(Relationship.CHILD);
    assertThat(loaded.getBirthDate()).contains(LocalDate.parse("2018-05-06"));
    assertThat(loaded.getMembershipId()).isEmpty();
    assertThat(loaded.getStatus()).isEqualTo(ProfileStatus.ACTIVE);
    assertThat(loaded.getCreatedBy()).isEqualTo(createdBy);
    assertThat(loaded.getCreatedAt()).isEqualTo(now);
    assertThat(loaded.getUpdatedAt()).isEqualTo(now);
    assertThat(loaded.isNew()).isFalse();

    // 计数（含一切状态）、按家庭读、改了再存走更新
    assertThat(memberProfileRepository.countByFamilyId(familyId)).isEqualTo(1);
    assertThat(memberProfileRepository.findByFamilyId(familyId, true))
        .extracting(MemberProfile::getId)
        .containsExactly(profile.getId());
    loaded.change("小张甲", Relationship.SIBLING, null, TODAY, now.plusSeconds(60));
    memberProfileRepository.save(loaded);
    MemberProfile reloaded = memberProfileRepository.findById(profile.getId()).orElseThrow();
    assertThat(reloaded.getName()).isEqualTo("小张甲");
    assertThat(reloaded.getBirthDate()).isEmpty();
    assertThat(reloaded.getUpdatedAt()).isEqualTo(now.plusSeconds(60));
  }

  @Test
  @DisplayName("findActiveMembershipOf：是成员时返回家庭的标识和角色，不是成员时为空（FAM-D14）")
  void findActiveMembershipOfReturnsFamilyIdAndRole() {
    // FAM-D14（设计 1.2 节）：成员返回只读视图（家庭的标识和角色）；没有成员关系的人为空
    UUID zhang = newUser();
    UUID li = newUser();
    Instant now = Instant.now(clock);
    String code = randomCode();
    Family family = Family.create(UUID.randomUUID(), "张家", Optional.empty(), zhang, now);
    family.issueInvitation(zhang, code, now);
    family.acceptInvitation(li, code, now);
    familyRepository.save(family);

    assertThat(familyRepository.findActiveMembershipOf(zhang))
        .hasValueSatisfying(view -> {
          assertThat(view.familyId()).isEqualTo(family.getId());
          assertThat(view.role()).isEqualTo(FamilyRole.ADMIN);
        });
    assertThat(familyRepository.findActiveMembershipOf(li))
        .hasValueSatisfying(view -> assertThat(view.role()).isEqualTo(FamilyRole.MEMBER));
    assertThat(familyRepository.findActiveMembershipOf(UUID.randomUUID())).isEmpty();
    // 只读视图的对照：existsActiveMembershipOf 和它一致
    assertThat(familyRepository.existsActiveMembershipOf(zhang)).isTrue();
    assertThat(familyRepository.existsActiveMembershipOf(UUID.randomUUID())).isFalse();
    // 邀请码找到家庭、查重（设计 1.2 节的 findByInvitationCode、invitationCodeExists）
    assertThat(familyRepository.findByInvitationCode(code)).contains(family.getId());
    assertThat(familyRepository.invitationCodeExists(code)).isTrue();
    String unused = randomCode();
    assertThat(familyRepository.findByInvitationCode(unused)).isEmpty();
    assertThat(familyRepository.invitationCodeExists(unused)).isFalse();
  }

  @Test
  @DisplayName("findByFamilyId 的次序：状态正常的在前、已归档的在后，各自按创建时间、标识（PROF-I02 的数据层）")
  void findByFamilyIdOrdersByStatusThenCreation() {
    // PROF-I02 的数据层（设计 2.3 节）：三个正常的、一个已归档的，创建时间的先后故意和姓名的次序相反——
    // 按姓名排（张三、李四、王五）和按创建时间排（王五、李四、张三）正好相反，两种写法在这里分得出来
    UUID createdBy = newUser();
    UUID familyId = newFamily(createdBy);
    Instant now = Instant.now(clock);
    MemberProfile laoZhang =
        MemberProfile.create(
            UUID.randomUUID(), familyId, "老张", Relationship.OTHER, null, createdBy, TODAY, now);
    memberProfileRepository.save(laoZhang);
    TestClock.advance(Duration.ofMillis(10));
    MemberProfile wangWu =
        MemberProfile.create(
            UUID.randomUUID(),
            familyId,
            "王五",
            Relationship.OTHER,
            null,
            createdBy,
            TODAY,
            Instant.now(clock));
    memberProfileRepository.save(wangWu);
    TestClock.advance(Duration.ofMillis(10));
    MemberProfile liSi =
        MemberProfile.create(
            UUID.randomUUID(),
            familyId,
            "李四",
            Relationship.OTHER,
            null,
            createdBy,
            TODAY,
            Instant.now(clock));
    memberProfileRepository.save(liSi);
    TestClock.advance(Duration.ofMillis(10));
    MemberProfile zhangSan =
        MemberProfile.create(
            UUID.randomUUID(),
            familyId,
            "张三",
            Relationship.OTHER,
            null,
            createdBy,
            TODAY,
            Instant.now(clock));
    memberProfileRepository.save(zhangSan);
    laoZhang.archive(Instant.now(clock));
    memberProfileRepository.save(laoZhang);

    // 默认列表：只有状态正常的三个，按创建时间、标识
    assertThat(memberProfileRepository.findByFamilyId(familyId, false))
        .extracting(MemberProfile::getName)
        .containsExactly("王五", "李四", "张三");
    // 带归档的：状态正常的在前（仍按创建时间、标识），已归档的排最后（它创建得最早）
    assertThat(memberProfileRepository.findByFamilyId(familyId, true))
        .extracting(MemberProfile::getName)
        .containsExactly("王五", "李四", "张三", "老张");
  }

  @AfterEach
  void resetTestClock() {
    TestClock.reset();
  }

  /** 随机造一个合式的邀请码（8 位、字符集内）：数据库的 ux_invitations_code 是全局唯一的，写死会互相撞。 */
  private static String randomCode() {
    ThreadLocalRandom random = ThreadLocalRandom.current();
    StringBuilder code = new StringBuilder(8);
    for (int i = 0; i < 8; i++) {
      code.append(CODE_ALPHABET.charAt(random.nextInt(CODE_ALPHABET.length())));
    }
    return code.toString();
  }

  /** 直接造一个用户（外键 fk_families_created_by、fk_family_memberships_user_id 要求真实存在），返回标识。 */
  private UUID newUser() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "famr" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接造一行家庭（创建人是给定的用户），返回家庭的标识。 */
  private UUID newFamily(UUID createdBy) {
    UUID familyId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO families (id, name, avatar, status, created_by, created_at, updated_at)
        VALUES (?::uuid, '测试家庭', 'default', 'ACTIVE', ?::uuid, ?, ?)
        """,
        familyId.toString(),
        createdBy.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return familyId;
  }
}
