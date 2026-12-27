package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.IdempotencyGateway;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.StoredResponse;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

/**
 * 幂等键网关的实现：具体的技术（{@code JdbcTemplate}，没有 JPA 的实体）只出现在这里。没有 JPA 的接口所以叫 Jdbc（计划 Task 4）。
 *
 * <p>占键、读结果、存结果三条和业务在同一个事务里提交或回滚（设计 1.4 节第 1、3 步），事务的边界在应用服务的公开方法上：
 * 这三条不自己开事务，有外层事务时加入它，没有时每条语句按自动提交立即生效（实际行为见 {@code IdempotencyAdapterIntegrationTest}）；占键用一条
 * {@code INSERT … ON CONFLICT (user_id, idempotency_key) DO NOTHING}，键已存在时这条插入等到占用它的那个事务结束。
 * 清除（{@link #deleteOlderThan}）是定时任务的编排调进来的，调用方没有事务：它在实现里按批各开一个事务 （{@code TransactionTemplate}，照
 * {@code CategoryRepositoryImpl.saveAll} 的先例），一批删了 0 行为止。
 */
@Repository
class JdbcIdempotencyAdapter implements IdempotencyGateway {

  private final JdbcTemplate jdbc;

  private final TransactionTemplate transactions;

  private final UuidV7Generator ids;

  private final Clock clock;

  /** 和 HTTP 响应用的是同一个实例（{@code JsonConfig}）：小数输出成字符串的约定一致。 */
  private final ObjectMapper objectMapper;

  JdbcIdempotencyAdapter(
      JdbcTemplate jdbc,
      TransactionTemplate transactions,
      UuidV7Generator ids,
      Clock clock,
      ObjectMapper objectMapper) {
    this.jdbc = jdbc;
    this.transactions = transactions;
    this.ids = ids;
    this.clock = clock;
    this.objectMapper = objectMapper;
  }

  @Override
  public boolean tryReserve(UUID userId, String key, String fingerprint) {
    Instant now = Instant.now(clock);
    int inserted =
        jdbc.update(
            "INSERT INTO idempotency_keys (id, user_id, idempotency_key, request_fingerprint,"
                + " created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?)"
                + " ON CONFLICT (user_id, idempotency_key) DO NOTHING",
            ids.next(),
            userId,
            key,
            fingerprint,
            toOffsetDateTime(now),
            toOffsetDateTime(now));
    return inserted == 1;
  }

  @Override
  public Optional<StoredResponse> findStored(UUID userId, String key) {
    List<StoredResponse> rows =
        jdbc.query(
            "SELECT request_fingerprint, response_status, response_body FROM idempotency_keys"
                + " WHERE user_id = ? AND idempotency_key = ?",
            (resultSet, rowNum) ->
                new StoredResponse(
                    resultSet.getString("request_fingerprint"),
                    resultSet.getObject("response_status", Integer.class),
                    // jsonb 读成文本：PostgreSQL 按自己的规则重排键和空白，读回来的文本和存进去的不一定逐字相同
                    resultSet.getString("response_body")),
            userId,
            key);
    return rows.stream().findFirst();
  }

  @Override
  public void storeResponse(UUID userId, String key, int status, Object body) {
    // 序列化在这里做（调整二）：应用层不依赖 Jackson，传进来的是响应对象
    jdbc.update(
        "UPDATE idempotency_keys SET response_status = ?, response_body = ?::jsonb, updated_at = ?"
            + " WHERE user_id = ? AND idempotency_key = ?",
        status,
        objectMapper.writeValueAsString(body),
        toOffsetDateTime(Instant.now(clock)),
        userId,
        key);
  }

  @Override
  public int deleteOlderThan(Instant threshold, int limit) {
    // 调用方（清除任务）没有事务，这里按批开：一批最多 limit 行，事务模板在类里包住这一次删除
    return transactions.execute(status ->
        jdbc.update(
            "DELETE FROM idempotency_keys WHERE id IN"
                + " (SELECT id FROM idempotency_keys WHERE created_at < ? ORDER BY id LIMIT ?)",
            toOffsetDateTime(threshold),
            limit));
  }

  /**
   * 时间绑定成 {@code OffsetDateTime}（UTC）：pgjdbc 42.7.15 的 {@code setObject} 不支持 {@code Instant}
   * （没有对应的分支），直接传会抛“Can't infer the SQL type”；迁移测试里对 {@code timestamptz} 绑定 {@code OffsetDateTime}
   * 的写法有先例，这里照它。
   */
  private static OffsetDateTime toOffsetDateTime(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }
}
