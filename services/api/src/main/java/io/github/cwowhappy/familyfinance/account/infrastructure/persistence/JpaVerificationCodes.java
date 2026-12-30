package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.VerificationCode;
import io.github.cwowhappy.familyfinance.account.domain.VerificationCodePurpose;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data 的接口（验证码）。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。
 *
 * <p>消费和失败计数各是一条更新语句（设计 1.2.3、1.6 节），并发下不靠“读出来改回去”，照 {@code JpaSessions} 的 {@code @Modifying} 先例。
 */
interface JpaVerificationCodes extends JpaRepository<VerificationCode, UUID> {

  /** 可用的行按发出时间倒序（最近一条在前面），取几条由仓储的实现决定。 */
  @Query(
      """
      select c from VerificationCode c
      where c.phoneBlindIndex = :phoneBlindIndex and c.purpose = :purpose
        and c.consumedAt is null and c.expiresAt > :now
      order by c.createdAt desc
      """)
  List<VerificationCode> findUsableByPhoneBlindIndexAndPurpose(
      @Param("phoneBlindIndex") String phoneBlindIndex,
      @Param("purpose") VerificationCodePurpose purpose,
      @Param("now") Instant now);

  /**
   * 不看可用性的行按发出时间倒序（方法名派生的查询，排序口径同上）：找回归的提交在可用性查询为空时， 靠它区分“输错作废”（次数到上限）和“过期、重放、从没发过”（F-006 设计 1.5
   * 节的执行期澄清）。
   */
  List<VerificationCode> findByPhoneBlindIndexAndPurposeOrderByCreatedAtDesc(
      String phoneBlindIndex, VerificationCodePurpose purpose);

  /** 一条更新语句原子消费：条件是没用掉且没过期，返回受影响行数（设计 1.6 节）；修改时间跟着刷新。 */
  @Modifying
  @Query(
      "update VerificationCode c set c.consumedAt = :now, c.updatedAt = :now"
          + " where c.id = :id and c.consumedAt is null and c.expiresAt > :now")
  int consumeIfUsable(@Param("id") UUID id, @Param("now") Instant now);

  /**
   * 一条更新语句记一次失败：次数加一，加到上限时同时作废（置用掉的时间），修改时间跟着刷新，条件是没用掉。上限从聚合的常量取、 语句里不写数字（设计 1.2.3 节的规则和聚合保持同一个来源）。
   */
  @Modifying
  @Query(
      "update VerificationCode c set c.attemptCount = c.attemptCount + 1,"
          + " c.consumedAt = case when c.attemptCount + 1 >= :maxAttempts then :now else c.consumedAt end,"
          + " c.updatedAt = :now"
          + " where c.id = :id and c.consumedAt is null")
  int recordFailedAttempt(
      @Param("id") UUID id, @Param("now") Instant now, @Param("maxAttempts") int maxAttempts);

  /** 配额按“盲索引 + 发出时间”数（60 秒一次和每天 10 条）。 */
  @Query(
      "select count(c) from VerificationCode c"
          + " where c.phoneBlindIndex = :phoneBlindIndex and c.createdAt >= :since")
  int countSentByPhoneSince(
      @Param("phoneBlindIndex") String phoneBlindIndex, @Param("since") Instant since);

  /** 每个用户每天 10 条按发起人数，换号码也算。 */
  @Query(
      "select count(c) from VerificationCode c"
          + " where c.userId = :userId and c.createdAt >= :since")
  int countSentByUserSince(@Param("userId") UUID userId, @Param("since") Instant since);

  /** 补偿删行（短信发送失败时删掉刚插入的那行，设计 1.5 节）：一条删除语句，不加载聚合。 */
  @Override
  @Modifying
  @Query("delete from VerificationCode c where c.id = :id")
  void deleteById(@Param("id") UUID id);

  /** 清理按过期时间删（决策 14）。 */
  @Modifying
  @Query("delete from VerificationCode c where c.expiresAt < :threshold")
  int deleteExpiredBefore(@Param("threshold") Instant threshold);
}
