package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Tag;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TagRepository;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 标签表 {@code tags} 的写入约束（迁移 V0012）和标签仓储的读写。用例是 TAG-D01、TAG-D02，见 test-cases/分类与标签.md。
 *
 * <p>约束直接用 JDBC 插行来验（照 {@code CategoriesMigrationTest} 的做法，绕过领域层，约束本身就是最后一道）；
 * 仓储的读写用真实的仓储在表上走一遍。服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）。用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class TagsMigrationTest extends AbstractIntegrationTest {

  @Autowired private TagRepository tagRepository;

  @Autowired private JdbcTemplate jdbcTemplate;

  /**
   * 取当前时间用的时钟，照应用里的做法截断到微秒（{@code config/DomainConfig}）：时间由调用方传给聚合，直接用 {@code Instant.now()}
   * 的话带着纳秒的时间（Linux 的系统时钟就是这样）写进数据库会被舍入，读出来就和保存时不一致。
   */
  @Autowired private Clock clock;

  @Test
  @DisplayName("同一账本内标签不重名：第二行被唯一约束拒绝，别的账本里同名可以（TAG-D01）")
  void nameIsUniqueWithinLedger() {
    // TAG-D01（设计 3.2 节；验收 27）：唯一约束 ux_tags_ledger_id_name
    UUID ledgerP = newLedger();
    UUID ledgerQ = newLedger();
    insertTag(UUID.randomUUID(), ledgerP, "报销", null);

    // 同一账本里同名的第二行被拒绝
    assertThatThrownBy(() -> insertTag(UUID.randomUUID(), ledgerP, "报销", null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_tags_ledger_id_name");
    // 另一个账本里同名可以
    assertThatCode(() -> insertTag(UUID.randomUUID(), ledgerQ, "报销", null))
        .doesNotThrowAnyException();
  }

  @Test
  @DisplayName("账本和创建人的外键：ledger_id、created_by 是随机的标识都被拒绝（TAG-D02）")
  void unknownLedgerAndCreatorAreRejected() {
    // TAG-D02（设计 3.2 节）：外键 fk_tags_ledger_id、fk_tags_created_by
    UUID ledgerId = newLedger();

    assertThatThrownBy(() -> insertTag(UUID.randomUUID(), UUID.randomUUID(), "坏账本", null))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_tags_ledger_id");
    assertThatThrownBy(() -> insertTag(UUID.randomUUID(), ledgerId, "坏创建人", UUID.randomUUID()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("fk_tags_created_by");
  }

  @Test
  @DisplayName("仓储的六个方法在真实的表上走一遍：保存、按账本读、按账本和标识读、按账本和名称读、计数、改名更新、删除")
  void repositoryRoundTripsTags() {
    UUID ledgerId = newLedger();
    UUID otherLedgerId = newLedger();
    UUID creatorId = newUser();
    Instant now = Instant.now(clock);

    // 没保存过的插入：persist，返回的就是传入的实例；保存之后不再当成新的（主键由应用赋值，决策 13）
    Tag lunch = Tag.create(UUID.randomUUID(), ledgerId, " 午餐 ", creatorId, now);
    Tag saved = tagRepository.save(lunch);
    assertThat(saved).isSameAs(lunch);
    assertThat(lunch.isNew()).isFalse();

    Tag trip = Tag.create(UUID.randomUUID(), ledgerId, "出差", creatorId, now);
    tagRepository.save(trip);
    Tag reimbursable = Tag.create(UUID.randomUUID(), ledgerId, "可报销", creatorId, now);
    tagRepository.save(reimbursable);

    // 按账本读：按名称排（名称在账本内唯一约束互斥，标识兜底只是排序值相同时结果稳定的保证）。
    // 排序是 Java 字符串的自然序（按 Unicode 码点，不是拼音）：出(51FA) < 午(5348) < 可(53EF)
    assertThat(tagRepository.findByLedgerId(ledgerId))
        .extracting(Tag::getName)
        .containsExactly("出差", "午餐", "可报销");
    assertThat(tagRepository.findByLedgerId(otherLedgerId)).isEmpty();

    // 按账本和标识读：不在这一账本里时为空（账本的隔离）。读回的是当前事务里新加载的实例，比标识不比同一个对象
    assertThat(tagRepository.findByLedgerIdAndId(ledgerId, reimbursable.getId()).map(Tag::getId))
        .contains(reimbursable.getId());
    assertThat(tagRepository.findByLedgerIdAndId(otherLedgerId, reimbursable.getId())).isEmpty();

    // 按账本和名称读
    assertThat(tagRepository.findByLedgerIdAndName(ledgerId, "午餐").map(Tag::getId))
        .contains(lunch.getId());
    assertThat(tagRepository.findByLedgerIdAndName(ledgerId, "加班")).isEmpty();

    // 计数
    assertThat(tagRepository.countByLedgerId(ledgerId)).isEqualTo(3);
    assertThat(tagRepository.countByLedgerId(otherLedgerId)).isZero();

    // 已经保存过的再保存走更新（merge）：改的名和修改时间落库
    reimbursable.rename(" 报销凭据 ", now.plusSeconds(60));
    tagRepository.save(reimbursable);
    Tag reloaded = tagRepository.findByLedgerIdAndId(ledgerId, reimbursable.getId()).orElseThrow();
    assertThat(reloaded.getName()).isEqualTo("报销凭据");
    assertThat(reloaded.getCreatedAt()).isEqualTo(now);
    assertThat(reloaded.getUpdatedAt()).isEqualTo(now.plusSeconds(60));
    assertThat(reloaded.isNew()).isFalse();

    // 删除是物理删除：删掉之后按账本和标识读不到，计数少一
    tagRepository.delete(lunch);
    assertThat(tagRepository.findByLedgerIdAndId(ledgerId, lunch.getId())).isEmpty();
    assertThat(tagRepository.countByLedgerId(ledgerId)).isEqualTo(2);
    // 别的账本不受影响
    assertThat(tagRepository.findByLedgerId(otherLedgerId)).isEmpty();
  }

  /** 造一个用户和一本个人账本，返回账本的标识（归属用户就是这个新用户）。 */
  private UUID newLedger() {
    UUID userId = newUser();
    UUID ledgerId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO ledgers (id, type, name, icon, base_currency, status,
            family_id, owner_user_id, created_by, created_at, updated_at)
        VALUES (?::uuid, 'PERSONAL', '测试账本', 'default', 'CNY', 'ACTIVE',
            NULL, ?::uuid, ?::uuid, ?, ?)
        """,
        ledgerId.toString(),
        userId.toString(),
        userId.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return ledgerId;
  }

  /** 直接造一个用户（不建会话），返回标识：外键 fk_tags_created_by 要求创建人是真实存在的用户。 */
  private UUID newUser() {
    UUID userId = UUID.randomUUID();
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, '散列值', '测试用户', 'ACTIVE', false, 0, ?, ?)
        """,
        userId.toString(),
        "tagw" + UUID.randomUUID().toString().substring(0, 8),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
    return userId;
  }

  /** 直接插一行标签：列的取值和迁移的约束对应（创建人可为空）。 */
  private void insertTag(UUID id, UUID ledgerId, String name, UUID createdBy) {
    jdbcTemplate.update(
        """
        INSERT INTO tags (id, ledger_id, name, created_by, created_at, updated_at)
        VALUES (?::uuid, ?::uuid, ?, ?::uuid, ?, ?)
        """,
        id.toString(),
        ledgerId.toString(),
        name,
        createdBy == null ? null : createdBy.toString(),
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }
}
