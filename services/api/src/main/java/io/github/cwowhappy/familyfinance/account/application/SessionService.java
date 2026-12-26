package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.account.domain.SessionToken;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.security.SecureRandom;
import java.time.Instant;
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

  public SessionService(SessionRepository sessions, UuidV7Generator idGenerator) {
    this.sessions = sessions;
    this.idGenerator = idGenerator;
  }

  /**
   * 签发会话（安全设计 3.1）：生成 32 字节的令牌，记下散列值、登录的地址和客户端，有效期 30 天。
   *
   * <p>{@code passwordChangeRequired} 记录签发那一刻用户是否处在“必须先改密码”的状态；会话本身不保存这个状态， 是否放行由每次请求按用户的当前状态判定（设计
   * 2.4 节）。
   *
   * @param userId 登录的用户
   * @param client 登录的客户端，地址和客户端标识都可空
   * @param now 签发的时刻
   * @return 新令牌：值进 Cookie，散列值已随聚合落库
   */
  @Transactional
  public SessionToken issue(
      UUID userId, boolean passwordChangeRequired, ClientInfo client, Instant now) {
    SessionToken token = SessionToken.generate(random);
    Session session =
        Session.issue(
            idGenerator.next(), userId, token.hash(), client.ipAddress(), client.userAgent(), now);
    sessions.save(session);
    return token;
  }

  /** 结束用户自己的一个会话（安全设计 3.1 第 4 条）：退出登录、被用户结束之后失效。 会话不是这个用户的、或者不存在时什么都不做（设计 2.2 节：都当没有发生过）。 */
  @Transactional
  public void revoke(UUID sessionId, UUID userId, Instant now) {
    sessions
        .findByIdAndUserId(sessionId, userId)
        .ifPresent(session -> sessions.save(revoked(session, now)));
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
