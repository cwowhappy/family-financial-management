package io.github.cwowhappy.familyfinance.account.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 验证码的仓储。定义在领域层，表示领域的持久化契约（代码规范 3.9）。
 *
 * <p>消费和失败计数是一条更新语句（设计 1.6 节），不靠“读出来改回去”——并发校验时受影响行数只有先到的请求是 1。写操作各自带事务边界 （照 {@code
 * SessionRepositoryImpl} 的做法）：校验、失败计数在落库事务边界之外独立提交，输错的计数不随落库事务回滚， “错 5 次作废”才成立（设计 1.5、1.6 节）。
 */
public interface VerificationCodeRepository {

  /** 保存聚合：没保存过的插入，已经保存过的更新。 */
  VerificationCode save(VerificationCode code);

  /** 这个手机号、这个用途最近一条没用掉没过期的验证码：校验时取它（按发出时间倒序取第一条，设计 1.2.3 节）。 */
  Optional<VerificationCode> findLatestUsable(
      String phoneBlindIndex, VerificationCodePurpose purpose, Instant now);

  /**
   * 这个手机号、这个用途最近一条验证码，不管是否可用（F-006 设计 1.5 节的执行期澄清）：找回归的提交在 {@link #findLatestUsable} 为空时要区分
   * “输错作废”（次数到上限，报 REVOKED）和“过期、重放、从没发过”（报 INVALID），两种情形可用性查询都查不到行， 靠这一个查询分开。
   */
  Optional<VerificationCode> findLatest(String phoneBlindIndex, VerificationCodePurpose purpose);

  /** 原子消费：一条更新语句把用掉的时间置为 now，条件是没用掉且没过期；返回受影响行数（0 行说明已被人先消费或已过期，设计 1.6 节）。 */
  int consumeIfUsable(UUID id, Instant now);

  /**
   * 记一次校验失败：一条更新语句把次数加一，加到 {@link VerificationCode#MAX_ATTEMPTS} 次时同时作废（置用掉的时间），
   * 条件是没用掉——已作废或已用掉的行受影响 0 行（设计 1.2.3、1.6 节）。
   */
  int recordFailedAttempt(UUID id, Instant now);

  /** 这个手机号自某个时刻以来发出的条数（含）：60 秒一次和每天 10 条按它数（设计 1.2.3 节）。 */
  int countSentByPhoneSince(String phoneBlindIndex, Instant since);

  /** 这个用户自某个时刻以来发出的条数（含）：每个用户每天 10 条按它数，换号码也算（设计 1.2.3 节）。 */
  int countSentByUserSince(UUID userId, Instant since);

  /** 删一行：短信发送失败的补偿——把刚插入的验证码行删掉再报发送失败（设计 1.5 节第 4 步）。 */
  void deleteById(UUID id);

  /** 删过期时间早于阈值的行（清理，决策 14），返回删除的行数。 */
  int deleteExpiredBefore(Instant threshold);
}
