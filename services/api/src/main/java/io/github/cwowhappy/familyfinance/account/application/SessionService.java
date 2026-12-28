package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.application.dto.SessionResponse;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.account.domain.SessionToken;
import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 会话的应用服务：会话的签发、结束和登录之外的编排（顺延、清理）都从这里走。
 *
 * <p>事务的边界在公开方法上（代码规范 3.8）。令牌在签发时生成，聚合里只存它的散列值（安全设计 3.1）。
 */
@Service
public class SessionService {

  /** 生成令牌用的随机数：{@code nextBytes} 线程安全，整个应用共用一个。 */
  private final SecureRandom random = new SecureRandom();

  private final SessionRepository sessions;

  private final UuidV7Generator idGenerator;

  private final RetentionProperties retention;

  public SessionService(
      SessionRepository sessions, UuidV7Generator idGenerator, RetentionProperties retention) {
    this.sessions = sessions;
    this.idGenerator = idGenerator;
    this.retention = retention;
  }

  /**
   * 签发会话（安全设计 3.1）：生成 32 字节的令牌，记下散列值、登录的地址和客户端，有效期 30 天。
   *
   * @param userId 登录的用户
   * @param client 登录的客户端，地址和客户端标识都可空
   * @param now 签发的时刻
   * @return 新令牌：值进 Cookie，散列值已随聚合落库
   */
  @Transactional
  public SessionToken issue(UUID userId, ClientInfo client, Instant now) {
    SessionToken token = SessionToken.generate(random);
    Session session =
        Session.issue(
            idGenerator.next(), userId, token.hash(), client.ipAddress(), client.userAgent(), now);
    sessions.save(session);
    return token;
  }

  /**
   * 结束用户自己的一个会话（安全设计 3.1 第 4 条）：退出登录、被用户结束之后失效。 撤销是幂等的：已经撤销的保持原来的撤销时间。
   *
   * @return 会话是这个用户的并且找到了时为真；不是自己的或者不存在时为假，调用方按“会话不存在”处理（设计 2.2 节的 404）
   */
  @Transactional
  public boolean revoke(UUID sessionId, UUID userId, Instant now) {
    return sessions
        .findByIdAndUserId(sessionId, userId)
        .map(session -> {
          sessions.save(revoked(session, now));
          return true;
        })
        .orElse(false);
  }

  /**
   * 撤销用户除指定会话之外的其它会话（安全设计 3.1 第 4 条）：修改密码之后当前会话保持有效。
   *
   * <p>这是一条更新语句：调用方在同一个事务里不要在撤销之后再读会话——持久化上下文里还是旧的快照。
   */
  @Transactional
  public int revokeOthers(UUID userId, UUID keepSessionId, Instant now) {
    return sessions.revokeOthers(userId, keepSessionId, now);
  }

  /**
   * 撤销用户的全部会话（安全设计 3.1 第 4 条）：运维命令重置密码之后所有会话失效，用户要用临时密码重新登录。
   *
   * <p>这是一条更新语句：调用方在同一个事务里不要在撤销之后再读会话——持久化上下文里还是旧的快照。
   *
   * @return 这次新撤销的行数（已经撤销的保持原来的撤销时间）
   */
  @Transactional
  public int revokeAll(UUID userId, Instant now) {
    return sessions.revokeAllByUserId(userId, now);
  }

  /**
   * 用户当前可用的会话（设计 2.2 节的会话列表）：没撤销且没过期，按最近使用时间倒序， 标出哪一个是发这次请求的会话。
   *
   * @param userId 当前的用户
   * @param currentSessionId 发这次请求的会话
   * @param now 判断“可用”的时刻
   */
  @Transactional(readOnly = true)
  public List<SessionResponse> listUsable(UUID userId, UUID currentSessionId, Instant now) {
    return sessions.findUsableByUserId(userId, now).stream()
        .map(session -> toResponse(session, currentSessionId))
        .toList();
  }

  /**
   * 清理已结束的会话（安全设计 3.1 第 4 条，设计 5.2 节）：删除过期时间或撤销时间早于 “{@code now} 减 {@code
   * app.retention.ended-session-days} 天”的会话。返回删除的行数。
   */
  @Transactional
  public int purgeEnded(Instant now) {
    return sessions.deleteEndedBefore(now.minus(Duration.ofDays(retention.endedSessionDays())));
  }

  /** 从聚合抄出字段（代码规范 3.6）：接口层不碰领域对象，令牌的散列值不出去（安全设计 3.1）。 */
  private static SessionResponse toResponse(Session session, UUID currentSessionId) {
    return new SessionResponse(
        session.getId(),
        session.getCreatedAt(),
        session.getLastUsedAt(),
        session.getExpiresAt(),
        session.getIpAddress(),
        session.getUserAgent(),
        session.getId().equals(currentSessionId));
  }

  /** 撤销会话并保存。撤销是幂等的：已经撤销的保持原来的撤销时间（聚合保证）。 */
  private Session revoked(Session session, Instant now) {
    session.revoke(now);
    return session;
  }

  /**
   * 顺延会话（设计 1.2 节）：距最近使用满 1 分钟时，一条更新语句把最近使用时间改成 {@code now}、过期时间 改成 {@code now} 加 30 天，返回更新的行数（不满 1
   * 分钟是 0）。
   */
  @Transactional
  public int touch(UUID sessionId, Instant now) {
    return sessions.touch(sessionId, now);
  }
}
