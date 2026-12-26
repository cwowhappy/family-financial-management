package io.github.cwowhappy.familyfinance.support;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** 集成测试里会话表的查询：断言“会话有没有被撤销”这类落库状态用，直接查库（用例之间互不依赖，各自造数据）。 */
public final class TestSessions {

  private final JdbcTemplate jdbcTemplate;

  public TestSessions(JdbcTemplate jdbcTemplate) {
    this.jdbcTemplate = jdbcTemplate;
  }

  /** 会话的撤销时间，没撤销时为 null。 */
  public Instant revokedAt(UUID sessionId) {
    return jdbcTemplate.queryForObject(
        "SELECT revoked_at FROM sessions WHERE id = ?::uuid",
        (rs, rowNum) ->
            rs.getObject("revoked_at", OffsetDateTime.class) == null
                ? null
                : rs.getObject("revoked_at", OffsetDateTime.class).toInstant(),
        sessionId.toString());
  }
}
