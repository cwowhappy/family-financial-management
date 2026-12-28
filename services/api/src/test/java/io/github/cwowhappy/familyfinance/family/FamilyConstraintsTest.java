package io.github.cwowhappy.familyfinance.family;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 家庭相关的四张表的写入约束（迁移 {@code V0013}）：每条约束用一个违反它的插入来验。 用例是 FAM-D02 到 FAM-D10，见 test-cases/家庭.md。
 *
 * <p>约束直接用 JDBC 插行来验（照 {@code TagsMigrationTest} 的做法，绕过领域层，约束本身就是最后一道）。
 * 用例之间互不依赖，各自造数据；插成员关系、邀请、档案之前先插用户和家庭（外键要求）。
 */
@IntegrationTest
class FamilyConstraintsTest extends AbstractIntegrationTest {

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("一个用户同时最多一条状态正常的成员关系：再插被拒，原来的结束之后能再插（FAM-D02）")
  void onlyOneActiveMembershipPerUser() {
    // FAM-D02（BR-01；决策 03）：带条件的唯一索引 ux_family_memberships_active_user
    UUID familyF1 = newFamily();
    UUID familyF2 = newFamily();
    UUID li = newUser();
    UUID membershipOfLi =
        insertMembership(
            UUID.randomUUID(), familyF1, li, "MEMBER", "ACTIVE", "INVITED", null, null);

    // 同一个用户在同一家庭的第二条状态正常的成员关系被拒绝
    assertThatThrownBy(() ->
            insertMembership(
                UUID.randomUUID(), familyF1, li, "MEMBER", "ACTIVE", "INVITED", null, null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_family_memberships_active_user");
    // 在别的家庭里也一样（BR-01：一个用户同时只在一个家庭）
    assertThatThrownBy(() ->
            insertMembership(
                UUID.randomUUID(), familyF2, li, "MEMBER", "ACTIVE", "INVITED", null, null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_family_memberships_active_user");

    // 原来那条改成已退出（CHECK 要求同时写离开时间和原因），名额腾出来，再插就能成
    jdbcTemplate.update(
        "UPDATE family_memberships SET status = 'LEFT', left_at = ?, left_reason = 'VOLUNTARY'"
            + " WHERE id = ?::uuid",
        OffsetDateTime.now(ZoneOffset.UTC),
        membershipOfLi.toString());
    assertThatCode(() ->
            insertMembership(
                UUID.randomUUID(), familyF1, li, "MEMBER", "ACTIVE", "INVITED", null, null))
        .doesNotThrowAnyException();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("membershipsThatViolateTheLeftCheck")
  @DisplayName("成员关系的离开状态要一致：ACTIVE 不带离开时间，已结束的必须带，原因必须是三个取值之一（FAM-D03）")
  void membershipLeftCheckIsEnforced(
      String description, String status, boolean withLeftAt, String reason) {
    // FAM-D03（设计 3.2 节的 ck_family_memberships_left）
    UUID familyId = newFamily();
    UUID userId = newUser();

    assertThatThrownBy(() ->
            insertMembership(
                UUID.randomUUID(),
                familyId,
                userId,
                "MEMBER",
                status,
                "INVITED",
                withLeftAt ? OffsetDateTime.now(ZoneOffset.UTC) : null,
                reason))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_family_memberships_left");
  }

  static Stream<Arguments> membershipsThatViolateTheLeftCheck() {
    return Stream.of(
        arguments("状态正常却带离开时间", "ACTIVE", true, null),
        arguments("已退出但没有离开时间", "LEFT", false, "VOLUNTARY"),
        arguments("离开原因是 OTHER", "REMOVED", true, "OTHER"));
  }

  @Test
  @DisplayName("邀请码在全部家庭的邀请里唯一：另一个家庭用同一个码被拒（FAM-D04）")
  void invitationCodeIsGloballyUnique() {
    // FAM-D04（设计 3.2 节的 ux_invitations_code）
    UUID familyF1 = newFamily();
    UUID familyF2 = newFamily();
    insertInvitation(UUID.randomUUID(), familyF1, "ABCDEFGH", "ACTIVE", null);

    assertThatThrownBy(
            () -> insertInvitation(UUID.randomUUID(), familyF2, "ABCDEFGH", "ACTIVE", null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_invitations_code");
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("codesThatViolateTheFormatCheck")
  @DisplayName("邀请码必须是 8 位、字符集内的字符：不合式的都被拒（FAM-D05）")
  void invitationCodeFormatCheckIsEnforced(String description, String code) {
    // FAM-D05（FS-ACC-04 输入字段；设计 3.2 节的 ck_invitations_code）。用已失效的状态插，
    // 免得撞上“同一家庭同时只有一个有效邀请”的带条件唯一索引
    UUID familyId = newFamily();

    assertThatThrownBy(() -> insertInvitation(UUID.randomUUID(), familyId, code, "INVALID", null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_invitations_code");
  }

  static Stream<Arguments> codesThatViolateTheFormatCheck() {
    return Stream.of(
        arguments("数字 0", "ABCDEFG0"),
        arguments("字母 O", "ABCDEFGO"),
        arguments("数字 1", "ABCDEFG1"),
        arguments("字母 I", "ABCDEFGI"),
        arguments("小写字母", "abcdefgH"),
        arguments("只有 7 位", "ABCDEFG"));
  }

  @Test
  @DisplayName("同一家庭同时只有一个有效邀请：第二条有效的被拒，已失效的和别的家庭的有效邀请不受影响（FAM-D06）")
  void onlyOneActiveInvitationPerFamily() {
    // FAM-D06（ACC-R02；设计 3.2 节的 ux_invitations_family_active）
    UUID familyF1 = newFamily();
    UUID familyF2 = newFamily();
    insertInvitation(UUID.randomUUID(), familyF1, "AAAA2222", "ACTIVE", null);

    assertThatThrownBy(
            () -> insertInvitation(UUID.randomUUID(), familyF1, "AAAA2223", "ACTIVE", null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_invitations_family_active");
    // 同一家庭的已失效邀请不算
    assertThatCode(() -> insertInvitation(UUID.randomUUID(), familyF1, "AAAA2224", "INVALID", null))
        .doesNotThrowAnyException();
    // 别的家庭的有效邀请不受影响
    assertThatCode(() -> insertInvitation(UUID.randomUUID(), familyF2, "BBBB2222", "ACTIVE", null))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("邀请的使用状态要一致：已使用必须有使用人，有效和失效不能有使用人（FAM-D07）")
  void invitationUsedCheckIsEnforced() {
    // FAM-D07（设计 3.2 节的 ck_invitations_used）
    UUID familyId = newFamily();
    UUID li = newUser();

    // 已使用但没有使用人
    assertThatThrownBy(
            () -> insertInvitation(UUID.randomUUID(), familyId, "CCCC2222", "USED", null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_invitations_used");
    // 有效却带着使用人
    assertThatThrownBy(
            () -> insertInvitation(UUID.randomUUID(), familyId, "CCCC2223", "ACTIVE", li))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_invitations_used");
    // 已使用且带着使用人：一致，能插
    assertThatCode(() -> insertInvitation(UUID.randomUUID(), familyId, "CCCC2224", "USED", li))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("一个成员关系最多绑定一个档案：第二个绑定同一个成员关系的被拒，没绑定的不受影响（FAM-D08）")
  void membershipBindsAtMostOneProfile() {
    // FAM-D08（BR-03；设计 3.2 节的 ux_member_profiles_membership）
    UUID familyId = newFamily();
    UUID zhang = newUser();
    UUID membershipOfZhang =
        insertMembership(
            UUID.randomUUID(), familyId, zhang, "ADMIN", "ACTIVE", "CREATED", null, null);
    insertProfile(UUID.randomUUID(), familyId, "小张", "SELF", "ACTIVE", membershipOfZhang, zhang);

    assertThatThrownBy(() ->
            insertProfile(
                UUID.randomUUID(), familyId, "张三", "OTHER", "ACTIVE", membershipOfZhang, zhang))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_member_profiles_membership");
    // 没绑定的档案不受影响（带条件的唯一索引只看非空的 membership_id）
    assertThatCode(
            () -> insertProfile(UUID.randomUUID(), familyId, "小李", "CHILD", "ACTIVE", null, zhang))
        .doesNotThrowAnyException();
    assertThatCode(
            () -> insertProfile(UUID.randomUUID(), familyId, "小王", "OTHER", "ACTIVE", null, zhang))
        .doesNotThrowAnyException();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("profilesThatViolateTheChecks")
  @DisplayName("档案的关系、状态、姓名的 CHECK 约束生效（FAM-D09）")
  void memberProfileChecksAreEnforced(
      String description,
      String relationship,
      String status,
      String name,
      String expectedInMessage) {
    // FAM-D09（设计 3.2 节的
    // ck_member_profiles_relationship、ck_member_profiles_status、ck_member_profiles_name）
    UUID familyId = newFamily();
    UUID createdBy = newUser();

    assertThatThrownBy(() ->
            insertProfile(UUID.randomUUID(), familyId, name, relationship, status, null, createdBy))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining(expectedInMessage);
  }

  static Stream<Arguments> profilesThatViolateTheChecks() {
    return Stream.of(
        arguments("关系是 COUSIN", "COUSIN", "ACTIVE", "小张", "ck_member_profiles_relationship"),
        arguments("状态是 DELETED", "SELF", "DELETED", "小张", "ck_member_profiles_status"),
        arguments("姓名是空串", "SELF", "ACTIVE", "", "ck_member_profiles_name"),
        // 21 个字进不了 varchar(20)：类型先把它拦下（“value too long”），CHECK 的上限由类型兜着，拒绝的效果相同
        arguments("姓名 21 个字", "SELF", "ACTIVE", "张".repeat(21), "value too long"));
  }

  @Test
  @DisplayName("账本归属家庭的外键：家庭账本归属不存在的家庭被拒，个人账本不归属家庭能插（FAM-D10）")
  void ledgerFamilyForeignKeyIsEnforced() {
    // FAM-D10（F-001 留下的外键；设计 3.2 节的 fk_ledgers_family_id）
    assertThatThrownBy(() -> insertLedger(UUID.randomUUID(), "FAMILY", UUID.randomUUID(), null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_ledgers_family_id");
    UUID owner = newUser();
    assertThatCode(() -> insertLedger(UUID.randomUUID(), "PERSONAL", null, owner))
        .doesNotThrowAnyException();
  }

  /** 直接造一个用户（照 {@code TagsMigrationTest} 的做法），返回标识。 */
  private UUID newUser() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "famc" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接插一行家庭（创建人是新造的用户），返回标识。 */
  private UUID newFamily() {
    UUID familyId = UUID.randomUUID();
    UUID createdBy = newUser();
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

  /** 直接插一行成员关系：角色、状态、加入方式、离开时间和离开原因由用例给。 */
  private UUID insertMembership(
      UUID id,
      UUID familyId,
      UUID userId,
      String role,
      String status,
      String joinMethod,
      OffsetDateTime leftAt,
      String leftReason) {
    jdbcTemplate.update(
        """
        INSERT INTO family_memberships (id, family_id, user_id, role, status, join_method,
            joined_at, left_at, left_reason, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?::uuid, ?, ?, ?, ?, ?::timestamptz, ?::text, ?::uuid, ?, ?)
        """,
        id.toString(),
        familyId.toString(),
        userId.toString(),
        role,
        status,
        joinMethod,
        OffsetDateTime.now(ZoneOffset.UTC),
        leftAt == null ? null : leftAt.toString(),
        leftReason,
        userId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return id;
  }

  /** 直接插一行邀请：状态和使用人由用例给，创建人是新造的用户（created_by 非空），有效期至当前时刻加 7 天。 */
  private void insertInvitation(UUID id, UUID familyId, String code, String status, UUID usedBy) {
    UUID createdBy = newUser();
    jdbcTemplate.update(
        """
        INSERT INTO invitations (id, family_id, code, status, created_by, expires_at, used_by,
            created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?, ?::uuid, ?, ?::uuid, ?, ?)
        """,
        id.toString(),
        familyId.toString(),
        code,
        status,
        createdBy.toString(),
        OffsetDateTime.now(ZoneOffset.UTC).plusDays(7),
        usedBy == null ? null : usedBy.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 直接插一行档案：姓名、关系、状态、绑定的成员关系由用例给。 */
  private void insertProfile(
      UUID id,
      UUID familyId,
      String name,
      String relationship,
      String status,
      UUID membershipId,
      UUID createdBy) {
    jdbcTemplate.update(
        """
        INSERT INTO member_profiles (id, family_id, name, relationship, birth_date, membership_id,
            status, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?, NULL, ?::uuid, ?, ?::uuid, ?, ?)
        """,
        id.toString(),
        familyId.toString(),
        name,
        relationship,
        membershipId == null ? null : membershipId.toString(),
        status,
        createdBy.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 直接插一行账本（照 {@code LedgersMigrationTest} 的做法）。 */
  private void insertLedger(UUID id, String type, UUID familyId, UUID ownerUserId) {
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, ?, '测试账本', 'default', 'CNY', 'ACTIVE', ?::uuid, ?::uuid, ?::uuid, ?, ?)
        """,
        id.toString(),
        type,
        familyId == null ? null : familyId.toString(),
        ownerUserId == null ? null : ownerUserId.toString(),
        ownerUserId == null ? null : ownerUserId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }
}
