package io.github.cwowhappy.familyfinance.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.UserStatus;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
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
 * {@code users} 表的迁移和仓储这条链路。用例是 ACC-D06、ACC-D11、ACC-D12 的 users 部分，见 test-cases/账号安全.md。
 *
 * <p>服务的上下文能启动，本身就说明实体和迁移对得上（{@code ddl-auto: validate}）；用例之间互不依赖，各自造数据。
 */
@IntegrationTest
class UsersMigrationTest extends AbstractIntegrationTest {

  @Autowired private UserRepository repository;

  @Autowired private UuidV7Generator idGenerator;

  @Autowired private Clock clock;

  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  @DisplayName("用户名重复被唯一约束拒绝")
  void uniqueUsernameIsEnforced() {
    // ACC-D06（设计 3.2 节的 ux_users_username）
    UUID firstId = UUID.randomUUID();
    String username = "dup" + randomSuffix();
    assertThatCode(() -> insertUser(firstId, username)).doesNotThrowAnyException();

    assertThatThrownBy(() -> insertUser(UUID.randomUUID(), username))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ux_users_username");
  }

  @Test
  @DisplayName("大写的用户名被 CHECK 约束拒绝")
  void lowercaseIsEnforced() {
    // ACC-D06（CHECK username = lower(username)，兜住不区分大小写）
    assertThatThrownBy(() -> insertUser(UUID.randomUUID(), "Zhang_" + randomSuffix()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessageContaining("ck_users_username");
  }

  @Test
  @DisplayName("保存后按标识和用户名都能读回，字段一致")
  void repositoryRoundTripsUser() {
    // ACC-D11、ACC-D12 的 users 部分（数据库规范 6.1；数据模型 3.7 第 1 条）
    Username username = Username.of("rt" + randomSuffix());
    User user = User.register(idGenerator.next(), username, "散列值", null, Instant.now(clock));

    repository.save(user);

    assertThat(repository.findById(user.getId()))
        .hasValueSatisfying(loaded -> {
          assertThat(loaded.getId()).isEqualTo(user.getId());
          assertThat(loaded.getUsername()).isEqualTo(username);
          assertThat(loaded.getPasswordHash()).isEqualTo("散列值");
          assertThat(loaded.getNickname()).isEqualTo("用户" + user.getId().toString().substring(32));
          assertThat(loaded.getStatus()).isEqualTo(UserStatus.ACTIVE);
          assertThat(loaded.isPasswordChangeRequired()).isFalse();
          assertThat(loaded.getCreatedAt()).isEqualTo(user.getCreatedAt());
        });
    assertThat(repository.findByUsername(username))
        .hasValueSatisfying(loaded -> assertThat(loaded.getId()).isEqualTo(user.getId()));
    assertThat(repository.findByUsername(Username.of("zz" + randomSuffix()))).isEmpty();
  }

  @Test
  @DisplayName("读出聚合、修改、再保存：登录失败的锁定写进了数据库")
  void updatesLoadedUser() {
    // 已保存过的聚合走 merge 更新（主键由应用赋值，决策 13；FS-ACC-01 异常第 5 条）
    Username username = Username.of("up" + randomSuffix());
    User user = User.register(idGenerator.next(), username, "散列值", null, Instant.now(clock));
    repository.save(user);

    Instant now = Instant.now(clock);
    User loaded = repository.findById(user.getId()).orElseThrow();
    for (int i = 0; i < 5; i++) {
      loaded.recordLoginFailure(now);
    }
    repository.save(loaded);

    assertThat(repository.findByUsername(username))
        .hasValueSatisfying(reloaded -> {
          assertThat(reloaded.isLockedAt(now)).isTrue();
          assertThat(reloaded.isLockedAt(now.plus(User.LOCK_DURATION))).isFalse();
        });
  }

  /** 直接插一行用户，列的取值和迁移的约束对应；时间用当前时刻。 */
  private void insertUser(UUID id, String username) {
    jdbcTemplate.update(
        """
        INSERT INTO users (id, username, password_hash, nickname, status,
            is_password_change_required, failed_login_count, created_at, updated_at)
        VALUES (?::uuid, ?, ?, ?, ?, ?, ?, ?, ?)
        """,
        id.toString(),
        username,
        "散列值",
        "昵称",
        "ACTIVE",
        false,
        0,
        OffsetDateTime.now(ZoneOffset.UTC),
        OffsetDateTime.now(ZoneOffset.UTC));
  }

  /** 每个用例自己造数据：用户名加一段随机的十六进制，保证互不相等。 */
  private static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
