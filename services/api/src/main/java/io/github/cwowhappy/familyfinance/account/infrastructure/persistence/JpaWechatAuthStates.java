package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.WechatAuthState;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Spring Data 的接口（微信授权状态）。只在基础设施层内部使用，所以不以 {@code Repository} 结尾，免得和领域层的仓储接口混淆。
 *
 * <p>消费和清理各是一条更新语句（设计 1.2.4、1.6 节），并发下不靠“读出来改回去”，照 {@code JpaVerificationCodes} 的
 * {@code @Modifying} 先例。
 */
interface JpaWechatAuthStates extends JpaRepository<WechatAuthState, UUID> {

  /** 凭散列找行（发起落库和回调用同一个函数算散列）。 */
  Optional<WechatAuthState> findByStateHash(byte[] stateHash);

  /** 一条更新语句原子消费：条件是没用掉且没过期，返回受影响行数（设计 1.6 节）；修改时间跟着刷新。 */
  @Modifying
  @Query(
      "update WechatAuthState s set s.consumedAt = :now, s.updatedAt = :now"
          + " where s.id = :id and s.consumedAt is null and s.expiresAt > :now")
  int consumeIfUsable(@Param("id") UUID id, @Param("now") Instant now);

  /** 清理按过期时间删（决策 14）。 */
  @Modifying
  @Query("delete from WechatAuthState s where s.expiresAt < :threshold")
  int deleteExpiredBefore(@Param("threshold") Instant threshold);
}
