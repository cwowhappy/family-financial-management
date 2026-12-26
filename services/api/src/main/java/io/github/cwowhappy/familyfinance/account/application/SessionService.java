package io.github.cwowhappy.familyfinance.account.application;

import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 会话的应用服务：登录之外对会话的编排（顺延、结束、清理）都从这里走。
 *
 * <p>事务的边界在公开方法上（代码规范 3.8）；这个任务先只有顺延，其它的随对应的用例再加。
 */
@Service
public class SessionService {

  private final SessionRepository sessions;

  public SessionService(SessionRepository sessions) {
    this.sessions = sessions;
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
