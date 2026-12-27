package io.github.cwowhappy.familyfinance.bookkeeping.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 幂等键的存取（决策 05、06，设计 1.4 节）：记一笔和转账的接口要求带 {@code Idempotency-Key}，键的行和业务写入在
 * 同一个事务里提交或回滚——业务失败时键一起回滚，客户端可以重试；提交了的键一定带着第一次的结果（24 小时后由清除任务删掉）。
 *
 * <p>定义在领域层，表示应用的持久化契约（代码规范 3.9）；实现在基础设施层（{@code JdbcTemplate}， {@code INSERT … ON CONFLICT DO
 * NOTHING}），不感知具体的技术。占键、读结果、存结果三条都在调用方的事务里执行，自己不开事务； 清除（{@code
 * deleteOlderThan}）按批删，一批一个事务，事务的边界在实现里 （清除任务的编排不管事务，代码规范 3.8）。
 */
public interface IdempotencyGateway {

  /**
   * 占住一个键（设计 1.4 节第 1 步）：一条 {@code INSERT … ON CONFLICT (user_id, idempotency_key) DO NOTHING}，
   * 插进去（键是新的）返回真；键已经存在时等待占用它的那个事务结束——提交了返回假，回滚了返回真。不“先查再插”： 唯一约束的异常会让 PostgreSQL 里的事务作废，后面什么都做不了。
   */
  boolean tryReserve(UUID userId, String key, String fingerprint);

  /** 读一个键的行（设计 1.4 节第 2 步）：指纹和第一次的结果——业务还在处理时结果还没有（{@code status}、{@code body} 为空）。键不在时为空。 */
  Optional<StoredResponse> findStored(UUID userId, String key);

  /**
   * 把第一次的结果写回键的行（设计 1.4 节第 4 步）：状态码和响应对象，和业务在同一个事务里提交。 正文由实现序列化成 JSON——应用层不依赖 Jackson（架构规则），序列化用的是和
   * HTTP 响应同一个 {@code ObjectMapper}， 小数输出成字符串的约定一致。
   */
  void storeResponse(UUID userId, String key, int status, Object body);

  /**
   * 删除创建时间早于 {@code threshold} 的键（清除任务用；键保存 24 小时，接口设计第 6 章第 3 条）： 边界是严格小于，创建时间正好等于 {@code
   * threshold} 的行留下；不带用户的条件，删的是所有用户的过期键。 按批删：这一批最多 {@code limit} 行，行按标识排序取，每一批删哪些是确定的；实现里一批一个事务，
   * 返回这一批删掉的行数（返回 0 就是删完了，循环由调用方做）。
   */
  int deleteOlderThan(Instant threshold, int limit);
}
