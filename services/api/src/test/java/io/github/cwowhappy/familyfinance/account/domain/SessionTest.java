package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 会话聚合。用例是 ACC-U14 到 ACC-U16（安全设计 3.1、设计 1.2），见 test-cases/账号安全.md。 */
class SessionTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");

  private final SecureRandom random = new SecureRandom();

  @Test
  @DisplayName("聚合里只有令牌的散列值和登录信息，过期时间是 30 天后")
  void storesHashNotToken() {
    // ACC-U14（安全设计 3.1 第 2 条）：数据库里不存令牌本身，聚合的公开方法取不回令牌
    byte[] tokenHash = SessionToken.generate(random).hash();
    Session session =
        Session.issue(UUID.randomUUID(), UUID.randomUUID(), tokenHash, "203.0.113.1", "测试客户端", T0);

    // 存进去的散列值就是令牌的全部痕迹；公开方法里没有令牌的值
    assertThat(session.getTokenHash()).isEqualTo(tokenHash).hasSize(32);
    assertThat(session.getCreatedAt()).isEqualTo(T0);
    assertThat(session.getLastUsedAt()).isEqualTo(T0);
    assertThat(session.getExpiresAt()).isEqualTo(T0.plus(Session.LIFETIME));
    assertThat(session.getRevokedAt()).isNull();
    assertThat(session.getIpAddress()).isEqualTo("203.0.113.1");
    assertThat(session.getUserAgent()).isEqualTo("测试客户端");
  }

  @Test
  @DisplayName("客户端超过 255 个字符截断到 255 个；地址和客户端可以为空")
  void truncatesLongUserAgentAndKeepsNulls() {
    byte[] tokenHash = SessionToken.generate(random).hash();
    UUID userId = UUID.randomUUID();

    Session truncated =
        Session.issue(UUID.randomUUID(), userId, tokenHash, null, "长".repeat(300), T0);
    assertThat(truncated.getUserAgent()).hasSize(255);

    Session without = Session.issue(UUID.randomUUID(), userId, tokenHash, null, null, T0);
    assertThat(without.getIpAddress()).isNull();
    assertThat(without.getUserAgent()).isNull();
  }

  @Test
  @DisplayName("没撤销且没过期才可用：恰好到过期时刻就不可用了")
  void isUsableOnlyWhenNotRevokedAndNotExpired() {
    // ACC-U15（安全设计 3.1 第 4 条；验收 12）：T0 签发，过期时间是 T0 加 30 天
    Session session = issuedAt(T0);

    assertThat(session.isUsableAt(T0)).isTrue();
    assertThat(session.isUsableAt(T0.plus(Session.LIFETIME).minusSeconds(1))).isTrue();
    assertThat(session.isUsableAt(T0.plus(Session.LIFETIME))).isFalse();
  }

  @Test
  @DisplayName("撤销之后就不可用，再撤销保持原来的撤销时间")
  void revokedSessionIsNotUsable() {
    // ACC-U15（安全设计 3.1 第 4 条）：退出登录、被结束、改密码或重置密码之后失效
    Session session = issuedAt(T0);
    session.revoke(T0.plusSeconds(1));

    assertThat(session.isUsableAt(T0.plusSeconds(1))).isFalse();
    assertThat(session.isUsableAt(T0.plusSeconds(2))).isFalse();
    assertThat(session.getRevokedAt()).isEqualTo(T0.plusSeconds(1));

    session.revoke(T0.plusSeconds(3));
    assertThat(session.getRevokedAt()).isEqualTo(T0.plusSeconds(1));
  }

  @Test
  @DisplayName("距最近使用满 1 分钟才该顺延")
  void extendsOnlyAfterOneMinute() {
    // ACC-U16（设计 1.2 节；验收 12、15）：写库由仓储的一条更新语句完成
    Session session = issuedAt(T0);

    assertThat(session.shouldExtend(T0.plusSeconds(30))).isFalse();
    assertThat(session.shouldExtend(T0.plusSeconds(60))).isTrue();
  }

  /** 在给定的时刻签发一个会话。 */
  private Session issuedAt(Instant now) {
    return Session.issue(
        UUID.randomUUID(),
        UUID.randomUUID(),
        SessionToken.generate(random).hash(),
        "203.0.113.1",
        null,
        now);
  }
}
