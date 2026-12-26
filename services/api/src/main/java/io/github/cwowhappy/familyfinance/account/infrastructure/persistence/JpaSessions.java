package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.Session;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data 的接口。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。 */
interface JpaSessions extends JpaRepository<Session, UUID> {

  Optional<Session> findByTokenHash(byte[] tokenHash);

  @Query(
      """
      select s from Session s
      where s.userId = :userId and s.revokedAt is null and s.expiresAt > :now
      order by s.lastUsedAt desc
      """)
  List<Session> findUsableByUserId(@Param("userId") UUID userId, @Param("now") Instant now);

  Optional<Session> findByIdAndUserId(UUID id, UUID userId);

  /** 已经撤销的保持原来的撤销时间：只更新还没撤销的行。 */
  @Modifying
  @Query(
      "update Session s set s.revokedAt = :at"
          + " where s.userId = :userId and s.revokedAt is null")
  int revokeAllByUserId(@Param("userId") UUID userId, @Param("at") Instant at);

  /** 同上：留下指定的那个，其余还没撤销的撤销。 */
  @Modifying
  @Query(
      "update Session s set s.revokedAt = :at"
          + " where s.userId = :userId and s.id <> :keepSessionId and s.revokedAt is null")
  int revokeOthers(
      @Param("userId") UUID userId,
      @Param("keepSessionId") UUID keepSessionId,
      @Param("at") Instant at);

  /** 顺延的条件（距最近使用满 1 分钟）和过期时间的算法由仓储的实现算好传进来，这条只管一条更新语句。 */
  @Modifying
  @Query(
      "update Session s set s.lastUsedAt = :now, s.expiresAt = :expiresAt"
          + " where s.id = :sessionId and s.lastUsedAt <= :threshold")
  int touch(
      @Param("sessionId") UUID sessionId,
      @Param("now") Instant now,
      @Param("threshold") Instant threshold,
      @Param("expiresAt") Instant expiresAt);

  @Modifying
  @Query("delete from Session s where s.expiresAt < :threshold or s.revokedAt < :threshold")
  int deleteEndedBefore(@Param("threshold") Instant threshold);
}
