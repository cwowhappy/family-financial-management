package io.github.cwowhappy.familyfinance.account.domain;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * 微信授权状态的仓储（决策 07，设计 1.2.4 节）：签发时插一行、回调时凭散列找行、单语句原子消费、清理按过期时间删。
 *
 * <p>消费和清理是一条更新语句（照 {@code VerificationCodeRepository} 的先例），并发下不靠“读出来改回去”；
 * 写操作由实现用事务模板包住，没有外层事务时（编排层）也能独立提交。
 */
public interface WechatAuthStateRepository {

  /** 插一行（发起授权时）。 */
  WechatAuthState save(WechatAuthState state);

  /** 凭散列找行：发起落库和回调都用 {@link WechatAuthState#hashOf(String)} 算散列，原值不落库。 */
  Optional<WechatAuthState> findByStateHash(byte[] stateHash);

  /** 一条更新语句原子消费：条件是没用掉且没过期；返回受影响行数（并发回调的第二个拿 0，设计 1.6 节）。 */
  int consumeIfUsable(UUID id, Instant now);

  /** 清理：删除 {@code expires_at} 早于阈值的行，返回删除行数（决策 14）。 */
  int deleteExpiredBefore(Instant threshold);
}
