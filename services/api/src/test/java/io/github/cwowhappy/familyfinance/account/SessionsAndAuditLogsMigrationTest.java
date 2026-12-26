package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.domain.AuditAction;
import io.github.cwowhappy.familyfinance.account.domain.AuditLog;
import io.github.cwowhappy.familyfinance.account.domain.AuditLogRepository;
import io.github.cwowhappy.familyfinance.account.domain.AuditResult;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.account.domain.SessionToken;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import io.github.cwowhappy.familyfinance.support.TestAccounts;
import io.github.cwowhappy.familyfinance.support.TestClients;
import io.github.cwowhappy.familyfinance.support.TestClock;
import io.github.cwowhappy.familyfinance.support.TestClockConfig;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * {@code sessions} 和 {@code audit_logs} 两张表的迁移和仓储这条链路。用例是 ACC-D07、ACC-D11、ACC-D12 的这两张表部分， 见
 * test-cases/账号安全.md。
 *
 * <p>服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）；用例之间互不依赖，各自造数据。时间的推移 用 {@code TestClock}
 * 拨（撤销、顺延和清理都拿显式的时刻当参数）。
 */
@IntegrationTest
@Import(TestClockConfig.class)
class SessionsAndAuditLogsMigrationTest extends AbstractIntegrationTest {

  /** 用例里的 T0，和 TestClock 的初始时间一致。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  @Autowired private UserRepository userRepository;

  @Autowired private SessionRepository sessionRepository;

  @Autowired private AuditLogRepository auditLogRepository;

  @Autowired private TestAccounts testAccounts;

  @Autowired private UuidV7Generator idGenerator;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @AfterEach
  void resetClock() {
    TestClock.reset();
  }

  @Test
  @DisplayName("令牌的散列值重复被唯一约束拒绝")
  void tokenHashIsUnique() {
    // ACC-D07（设计 3.2 节的 ux_sessions_token_hash）：仓储签发的会话是第一行，再插一行同样的散列值
    TestAccounts.TestAccount account = testAccounts.create("tkn" + randomSuffix());
    byte[] tokenHash = SessionToken.fromCookie(account.token()).orElseThrow().hash();

    assertThatThrownBy(() ->
            insertSession(
                UUID.randomUUID(), account.userId(), tokenHash, OffsetDateTime.now(ZoneOffset.UTC)))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_sessions_token_hash");
  }

  @Test
  @DisplayName("保存后按散列值读回，可用的查询、撤销、顺延和清理都符合预期")
  void sessionRepositoryRoundTripsAndQueries() {
    // ACC-D11、ACC-D12 的 sessions 部分（数据库规范 6.1；数据模型 3.7 第 1 条）
    // 清理是按时间的全表删除，别的用例留下的行会进它的计数；先清空这张表，断言才只看得到自己的数据
    jdbcTemplate.update("DELETE FROM sessions");
    TestClock.set(T0);
    UUID userId = newUser("roundtrip");
    UUID otherUserId = newUser("otheruser");

    // 保存：一个用户三个会话，最近使用时间依次错开；另一个用户一个会话，不参与前面的查询
    Session first = issueAndSave(userId, T0);
    Session second = issueAndSave(userId, T0.plusSeconds(1));
    Session third = issueAndSave(userId, T0.plusSeconds(2));
    Session fourth = issueAndSave(otherUserId, T0);

    // 按散列值读回，字段一致；不是任何一个会话的散列值查不到
    Session loaded = sessionRepository.findByTokenHash(first.getTokenHash()).orElseThrow();
    assertThat(loaded.getId()).isEqualTo(first.getId());
    assertThat(loaded.getUserId()).isEqualTo(userId);
    assertThat(loaded.getTokenHash()).isEqualTo(first.getTokenHash());
    assertThat(loaded.getCreatedAt()).isEqualTo(T0);
    assertThat(loaded.getLastUsedAt()).isEqualTo(T0);
    assertThat(loaded.getExpiresAt()).isEqualTo(T0.plus(Session.LIFETIME));
    assertThat(loaded.getRevokedAt()).isNull();
    assertThat(loaded.getIpAddress()).isEqualTo(first.getIpAddress());
    assertThat(loaded.getUserAgent()).isEqualTo(first.getUserAgent());
    assertThat(sessionRepository.findByTokenHash(new byte[32])).isEmpty();

    // 可用的会话：只算没撤销且没过期的，按最近使用时间倒序，只看这个用户的
    assertThat(sessionRepository.findUsableByUserId(userId, T0))
        .extracting(Session::getId)
        .containsExactly(third.getId(), second.getId(), first.getId());
    assertThat(sessionRepository.findUsableByUserId(otherUserId, T0))
        .extracting(Session::getId)
        .containsExactly(fourth.getId());

    // 按标识和用户一起查：归属对得上才找得到
    assertThat(sessionRepository.findByIdAndUserId(first.getId(), userId)).isPresent();
    assertThat(sessionRepository.findByIdAndUserId(first.getId(), otherUserId)).isEmpty();

    // 撤销第一个之后，可用的会话里没有它
    TestClock.advance(Duration.ofSeconds(3)); // 到 T0 加 3 秒
    Session toRevoke = sessionRepository.findByIdAndUserId(first.getId(), userId).orElseThrow();
    toRevoke.revoke(Instant.now(clock));
    sessionRepository.save(toRevoke);
    assertThat(sessionRepository.findUsableByUserId(userId, Instant.now(clock)))
        .extracting(Session::getId)
        .containsExactly(third.getId(), second.getId());
    assertThat(sessionRepository.findByTokenHash(first.getTokenHash()).orElseThrow().getRevokedAt())
        .isEqualTo(T0.plusSeconds(3));

    // 顺延之外的撤销：留下指定的那个，其余的撤销；已经撤销的保持原来的撤销时间
    assertThat(sessionRepository.revokeOthers(userId, second.getId(), T0.plusSeconds(4)))
        .isEqualTo(1); // 只有第三个还没撤销
    assertThat(sessionRepository.findUsableByUserId(userId, T0.plusSeconds(4)))
        .extracting(Session::getId)
        .containsExactly(second.getId());
    assertThat(
            sessionRepository.findByIdAndUserId(first.getId(), userId).orElseThrow().getRevokedAt())
        .isEqualTo(T0.plusSeconds(3));
    assertThat(
            sessionRepository.findByIdAndUserId(third.getId(), userId).orElseThrow().getRevokedAt())
        .isEqualTo(T0.plusSeconds(4));

    // 顺延：距最近使用不满 1 分钟不写库，满了才写，过期时间推到 30 天后
    assertThat(sessionRepository.touch(second.getId(), T0.plusSeconds(60))).isZero();
    assertThat(sessionRepository.touch(second.getId(), T0.plusSeconds(61))).isEqualTo(1);
    Session extended = sessionRepository.findByIdAndUserId(second.getId(), userId).orElseThrow();
    assertThat(extended.getLastUsedAt()).isEqualTo(T0.plusSeconds(61));
    assertThat(extended.getExpiresAt()).isEqualTo(T0.plusSeconds(61).plus(Session.LIFETIME));

    // 清理：撤销时间或过期时间早于阈值的删掉，其余的留着
    assertThat(sessionRepository.deleteEndedBefore(T0.plusSeconds(5))).isEqualTo(2);
    assertThat(sessionRepository.findByIdAndUserId(first.getId(), userId)).isEmpty();
    assertThat(sessionRepository.findByIdAndUserId(third.getId(), userId)).isEmpty();
    assertThat(sessionRepository.findByIdAndUserId(second.getId(), userId)).isPresent();

    // 过期了的也删掉：先删到另一个用户的会话过期之后，再删掉顺延过的第二个
    assertThat(sessionRepository.deleteEndedBefore(T0.plus(Session.LIFETIME).plusSeconds(1)))
        .isEqualTo(1);
    assertThat(sessionRepository.findByIdAndUserId(second.getId(), userId)).isPresent();
    assertThat(
            sessionRepository.deleteEndedBefore(
                T0.plusSeconds(61).plus(Session.LIFETIME).plusSeconds(1)))
        .isEqualTo(1);
    assertThat(sessionRepository.findByIdAndUserId(second.getId(), userId)).isEmpty();

    // 全部撤销：重置密码之后这个用户的所有会话失效（安全设计 3.1 第 4 条）
    Session fifth = issueAndSave(userId, T0.plusSeconds(100));
    Session sixth = issueAndSave(userId, T0.plusSeconds(100));
    assertThat(sessionRepository.revokeAllByUserId(userId, T0.plusSeconds(101))).isEqualTo(2);
    assertThat(sessionRepository.findUsableByUserId(userId, T0.plusSeconds(101))).isEmpty();
    assertThat(
            sessionRepository.findByIdAndUserId(fifth.getId(), userId).orElseThrow().getRevokedAt())
        .isEqualTo(T0.plusSeconds(101));
    assertThat(
            sessionRepository.findByIdAndUserId(sixth.getId(), userId).orElseThrow().getRevokedAt())
        .isEqualTo(T0.plusSeconds(101));
  }

  @Test
  @DisplayName("审计日志只能插入和按时间删除，用户和地址可以为空")
  void auditLogsAreAppendOnlyThroughRepository() {
    // ACC-D11、ACC-D12 的 audit_logs 部分（安全设计第 10 章）：只有 save 和 deleteCreatedBefore
    // 行数断言只看得到自己的数据：先清空这张表（别的用例可能留过行），照 sessions 那个用例的做法
    jdbcTemplate.update("DELETE FROM audit_logs");
    TestAccounts.TestAccount account = testAccounts.create("audit" + randomSuffix());
    String ipAddress = TestClients.clientIp();

    // 一条带用户和地址的（登录成功），一条用户为空、地址也为空的（登录失败时输入的用户名不存在，或运维命令写的）
    auditLogRepository.save(
        AuditLog.record(
            idGenerator.next(),
            account.userId(),
            AuditAction.LOGIN_SUCCESS,
            account.username(),
            AuditResult.SUCCESS,
            ipAddress,
            T0));
    auditLogRepository.save(
        AuditLog.record(
            idGenerator.next(),
            null,
            AuditAction.LOGIN_FAILURE,
            "nobody",
            AuditResult.FAILURE,
            null,
            T0.plusSeconds(1)));

    // 仓储没有查询，直接看表：插入的内容都在
    List<Map<String, Object>> rows = queryAuditLogs();
    assertThat(rows).hasSize(2);
    Map<String, Object> success = rows.get(0);
    assertThat(String.valueOf(success.get("user_id"))).isEqualTo(account.userId().toString());
    assertThat(success.get("action")).isEqualTo("LOGIN_SUCCESS");
    assertThat(success.get("target")).isEqualTo(account.username());
    assertThat(success.get("result")).isEqualTo("SUCCESS");
    assertThat(success.get("ip_address")).isEqualTo(ipAddress);
    assertThat(success.get("created_at")).isEqualTo(T0);
    // 只追加的记录没有修改：updated_at 插入时和 created_at 相同（设计 3.2 节）
    assertThat(success.get("updated_at")).isEqualTo(T0);
    Map<String, Object> failure = rows.get(1);
    assertThat(failure.get("user_id")).isNull();
    assertThat(failure.get("action")).isEqualTo("LOGIN_FAILURE");
    assertThat(failure.get("target")).isEqualTo("nobody");
    assertThat(failure.get("result")).isEqualTo("FAILURE");
    assertThat(failure.get("ip_address")).isNull();

    // 按时间清理：发生时间早于阈值的删掉，恰好到阈值的不算
    assertThat(auditLogRepository.deleteCreatedBefore(T0.plusSeconds(1))).isEqualTo(1);
    assertThat(queryAuditLogs()).hasSize(1);
    assertThat(auditLogRepository.deleteCreatedBefore(T0.plusSeconds(2))).isEqualTo(1);
    assertThat(queryAuditLogs()).isEmpty();
  }

  /** 直接造一个用户，时间取时钟的当前时刻。不建会话，会话留给用例自己控制。 */
  private UUID newUser(String prefix) {
    User user =
        User.register(
            idGenerator.next(),
            Username.of(prefix + randomSuffix()),
            "散列值",
            null,
            Instant.now(clock));
    return userRepository.save(user).getId();
  }

  /** 签发并保存一个会话，登录的地址由 {@code TestClients} 分配。 */
  private Session issueAndSave(UUID userId, Instant at) {
    byte[] tokenHash = SessionToken.generate(new SecureRandom()).hash();
    Session session =
        Session.issue(idGenerator.next(), userId, tokenHash, TestClients.clientIp(), "测试客户端", at);
    return sessionRepository.save(session);
  }

  /** 直接插一行会话，列的取值和迁移的约束对应。 */
  private void insertSession(UUID id, UUID userId, byte[] tokenHash, OffsetDateTime at) {
    jdbcTemplate.update(
        """
        INSERT INTO sessions (id, user_id, token_hash, created_at, last_used_at, expires_at)
        VALUES (?::uuid, ?::uuid, ?, ?, ?, ?)
        """,
        id.toString(),
        userId.toString(),
        tokenHash,
        at,
        at,
        at.plus(Session.LIFETIME));
  }

  /** 审计日志表里的全部行，按发生时间排；时间用 JDBC 4.2 的类型转换取成 Instant。 */
  private List<Map<String, Object>> queryAuditLogs() {
    return jdbcTemplate.query(
        "SELECT user_id, action, target, result, ip_address, created_at, updated_at"
            + " FROM audit_logs ORDER BY created_at",
        (rs, rowNum) -> {
          Map<String, Object> row = new LinkedHashMap<>();
          row.put("user_id", rs.getObject("user_id"));
          row.put("action", rs.getString("action"));
          row.put("target", rs.getString("target"));
          row.put("result", rs.getString("result"));
          row.put("ip_address", rs.getString("ip_address"));
          row.put("created_at", rs.getObject("created_at", OffsetDateTime.class).toInstant());
          row.put("updated_at", rs.getObject("updated_at", OffsetDateTime.class).toInstant());
          return row;
        });
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
