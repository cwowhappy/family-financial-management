package io.github.cwowhappy.familyfinance.support;

import io.github.cwowhappy.familyfinance.account.domain.PasswordHashGateway;
import io.github.cwowhappy.familyfinance.account.domain.Session;
import io.github.cwowhappy.familyfinance.account.domain.SessionRepository;
import io.github.cwowhappy.familyfinance.account.domain.SessionToken;
import io.github.cwowhappy.familyfinance.account.domain.User;
import io.github.cwowhappy.familyfinance.account.domain.UserRepository;
import io.github.cwowhappy.familyfinance.account.domain.Username;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.Account;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.AccountType;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CreditTerms;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import io.github.cwowhappy.familyfinance.shared.domain.model.Money;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 测试用的账号：直接用仓储造一个用户和一个可用的会话，不走注册的接口（用例之间互不依赖，每条用例自己造数据）。
 *
 * <p>注册、登录的接口（Task 10）已经有了，但用例只想要一个“已登录、口令已知”的状态时， 直接造是最快的：拿 {@link TestAccount#token()} 设 {@code
 * ffm_session} 的 Cookie，拿 {@link TestAccount#password()} 登录或做登录之外的操作（改密码之类的）。口令的散列用测试配置下很便宜的 {@code
 * PasswordHashGateway}。
 *
 * <p>造账号时也把注册的其余产物建好：个人账本和账本里的预置分类 （FS-ACC-02 第 1 步；由 {@code LedgerService.createPersonalLedger}
 * 在它自己的事务里完成）， 账本的标识在 {@link TestAccount#ledgerId()} 里。
 */
@Component
public class TestAccounts {

  private final UserRepository users;

  private final SessionRepository sessions;

  private final PasswordHashGateway passwordHashGateway;

  private final LedgerService ledgerService;

  private final AccountRepository accounts;

  private final UuidV7Generator idGenerator;

  private final Clock clock;

  TestAccounts(
      UserRepository users,
      SessionRepository sessions,
      PasswordHashGateway passwordHashGateway,
      LedgerService ledgerService,
      AccountRepository accounts,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.users = users;
    this.sessions = sessions;
    this.passwordHashGateway = passwordHashGateway;
    this.ledgerService = ledgerService;
    this.accounts = accounts;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /** 造一个不必先改密码的账号。 */
  public TestAccount create(String username) {
    return create(username, false);
  }

  /** 造一个账号；必须先改密码时，用 {@code resetPasswordByOperator} 标上（FS-ACC-01 找回密码第 11 步）。 */
  public TestAccount create(String username, boolean passwordChangeRequired) {
    Objects.requireNonNull(username, "用户名不能为空");
    String password = "Correct-horse-" + UUID.randomUUID().toString().substring(0, 8);
    String passwordHash = passwordHashGateway.hash(password);
    Instant now = Instant.now(clock);
    User user = User.register(idGenerator.next(), Username.of(username), passwordHash, null, now);
    if (passwordChangeRequired) {
      user.resetPasswordByOperator(passwordHash);
    }
    users.save(user);

    SessionToken token = SessionToken.generate(new SecureRandom());
    Session session =
        Session.issue(
            idGenerator.next(), user.getId(), token.hash(), TestClients.clientIp(), null, now);
    sessions.save(session);
    UUID ledgerId = ledgerService.createPersonalLedger(user.getId(), now).id();
    return new TestAccount(
        user.getId(), username, password, token.value(), session.getId(), ledgerId);
  }

  /** 给已有的用户再开一个会话：令牌和会话是新的，其余的资料不变。 登录的接口走注册口令的那条路，用例要“多一个会话”（换设备又登录）时直接在这里造一个最快。 */
  public TestAccount newSession(TestAccount existing) {
    Objects.requireNonNull(existing, "已有的账号不能为空");
    SessionToken token = SessionToken.generate(new SecureRandom());
    Session session =
        Session.issue(
            idGenerator.next(),
            existing.userId(),
            token.hash(),
            TestClients.clientIp(),
            null,
            Instant.now(clock));
    sessions.save(session);
    return new TestAccount(
        existing.userId(),
        existing.username(),
        existing.password(),
        token.value(),
        session.getId(),
        existing.ledgerId());
  }

  /**
   * 造一个资金账户（直接用 {@link Account#create} 加仓储，不经接口）：币种人民币， 图标缺省按类型填，排序接在这个账本里现有账户（含已归档）的最后，创建人就是传入的用户。
   * 信用卡的条款用 {@code CreditTerms.of} 组好传入，其余类型传 {@code null}。
   *
   * <p>时间是注入的时钟（用 {@code TestClock} 的集成测试里就是拨好的时刻），标识由 {@link UuidV7Generator} 生成。 仓储的 {@code save}
   * 自带事务模板，不在事务里也能跑。
   */
  public Account createAccount(
      UUID ledgerId,
      UUID userId,
      String name,
      AccountType type,
      CreditTerms terms,
      String openingBalance,
      LocalDate openingDate) {
    Objects.requireNonNull(ledgerId, "账本不能为空");
    Objects.requireNonNull(userId, "用户不能为空");
    Objects.requireNonNull(name, "名称不能为空");
    Objects.requireNonNull(type, "类型不能为空");
    Objects.requireNonNull(openingBalance, "期初余额不能为空");
    Objects.requireNonNull(openingDate, "期初日期不能为空");
    Instant now = Instant.now(clock);
    Account account =
        Account.create(
            idGenerator.next(),
            ledgerId,
            name,
            type,
            "CNY",
            null,
            nextSortOrder(ledgerId),
            Money.of(openingBalance, "CNY"),
            openingDate,
            terms,
            userId,
            now);
    return accounts.save(account);
  }

  /** 造一个已归档的资金账户（其余同 {@link #createAccount}）：造好之后归档，再保存一次。 */
  public Account createArchivedAccount(
      UUID ledgerId,
      UUID userId,
      String name,
      AccountType type,
      CreditTerms terms,
      String openingBalance,
      LocalDate openingDate) {
    Account account =
        createAccount(ledgerId, userId, name, type, terms, openingBalance, openingDate);
    account.archive(Instant.now(clock));
    return accounts.save(account);
  }

  /** 账本里现有账户（含已归档）的最大排序加 1，没有账户时是 0（新建的排在最后）。 */
  private int nextSortOrder(UUID ledgerId) {
    return accounts.findAllByLedgerId(ledgerId, true).stream()
            .mapToInt(Account::getSortOrder)
            .max()
            .orElse(-1)
        + 1;
  }

  /** 造好的账号：登录要用的几样东西都在，账本的标识也在。 */
  public record TestAccount(
      UUID userId, String username, String password, String token, UUID sessionId, UUID ledgerId) {}
}
