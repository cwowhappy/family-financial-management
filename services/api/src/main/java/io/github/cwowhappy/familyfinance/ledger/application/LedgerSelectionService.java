package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerPermission;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelection;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelectionRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 记住当前选中的账本（FS-ACC-07 第 2 步，决策 05）：选择跨会话都记得，每个用户只有一行。
 *
 * <p>选的账本必须先过访问校验（GR-03）；当前选中的账本访问不了（被删除、转给了别人）时， 退回这个人的个人账本（LGR-U04），不让请求失败。
 */
@Service
public class LedgerSelectionService {

  private final LedgerSelectionRepository selections;

  private final LedgerRepository ledgers;

  private final LedgerAccessService access;

  private final UuidV7Generator idGenerator;

  private final Clock clock;

  public LedgerSelectionService(
      LedgerSelectionRepository selections,
      LedgerRepository ledgers,
      LedgerAccessService access,
      UuidV7Generator idGenerator,
      Clock clock) {
    this.selections = selections;
    this.ledgers = ledgers;
    this.access = access;
    this.idGenerator = idGenerator;
    this.clock = clock;
  }

  /**
   * 记下选中的账本：先校验对这个账本有读取权限，再记下来。每个用户只有一行（决策 05）： 第一次选择是插入，再次选择是更新已有那一行，不另插一行。
   *
   * <p>并发的首次选择（两个请求同时给同一个用户第一次选账本）由唯一约束 {@code ux_ledger_selections_user_id} 兜底：校验都通过、都去插行时， 输的一方得到
   * 500。不变量没有被破坏，触发条件极苛刻，暂不做重试。
   *
   * @param userId 当前的用户
   * @param ledgerId 要选中的账本
   * @return 记下的账本的标识
   */
  @Transactional
  public UUID select(UUID userId, UUID ledgerId) {
    access.requireAccess(userId, ledgerId, LedgerPermission.READ);
    Instant now = Instant.now(clock);
    LedgerSelection selection =
        selections
            .findByUserId(userId)
            .map(existing -> {
              existing.pointTo(ledgerId, now);
              return existing;
            })
            .orElseGet(() -> LedgerSelection.of(idGenerator.next(), userId, ledgerId, now));
    return selections.save(selection).getLedgerId();
  }

  /**
   * 当前选中的账本（FS-ACC-07 第 2 步）：没记下，或者记下的账本现在访问不了， 返回这个人的个人账本（LGR-U04）。个人账本一定有——注册时就建好了（FS-ACC-02 第 1
   * 步）； 真的没有说明数据出了问题，按预料之外的错误处理。
   *
   * <p>“现在访问不了”在这里是预期中的分支，所以用 {@link LedgerAccessService#canAccess} 查询（不抛异常）， 不让异常穿过事务边界。
   *
   * @param userId 当前的用户
   * @return 当前选中的账本的标识
   */
  @Transactional(readOnly = true)
  public UUID current(UUID userId) {
    Optional<UUID> remembered = selections.findByUserId(userId).map(LedgerSelection::getLedgerId);
    if (remembered.isPresent()
        && access.canAccess(userId, remembered.get(), LedgerPermission.READ)) {
      return remembered.get();
    }
    return personalLedgerId(userId);
  }

  /**
   * 记下的账本（决策 09）：只读出来，不做回退、不判访问——回退发生在 {@link #current}。 账本列表的 {@code fellBackToPersonal}
   * 靠“记下的”和“当前的” 是不是同一本算出来（PER-U05）： 记下的账本访问不了、这次返回的是个人账本时为真。
   *
   * @param userId 当前的用户
   * @return 记下的账本的标识，没记下时为空
   */
  @Transactional(readOnly = true)
  public Optional<UUID> remembered(UUID userId) {
    return selections.findByUserId(userId).map(LedgerSelection::getLedgerId);
  }

  /** 这个人的个人账本（BR-02 保证最多一本状态正常的）。 */
  private UUID personalLedgerId(UUID userId) {
    return ledgers.findByOwnerUserId(userId).stream()
        .filter(ledger -> ledger.getType() == LedgerType.PERSONAL)
        .map(Ledger::getId)
        .findFirst()
        .orElseThrow(() -> new IllegalStateException("用户还没有个人账本：" + userId));
  }
}
