package io.github.cwowhappy.familyfinance.ledger.application;

import io.github.cwowhappy.familyfinance.ledger.domain.Ledger;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerPermission;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelection;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerSelectionRepository;
import io.github.cwowhappy.familyfinance.ledger.domain.LedgerType;
import io.github.cwowhappy.familyfinance.ledger.domain.service.PermissionMatrixDomainService;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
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

  private final PermissionMatrixDomainService permissionMatrix;

  private final UuidV7Generator idGenerator;

  public LedgerSelectionService(
      LedgerSelectionRepository selections,
      LedgerRepository ledgers,
      LedgerAccessService access,
      PermissionMatrixDomainService permissionMatrix,
      UuidV7Generator idGenerator) {
    this.selections = selections;
    this.ledgers = ledgers;
    this.access = access;
    this.permissionMatrix = permissionMatrix;
    this.idGenerator = idGenerator;
  }

  /**
   * 记下选中的账本：先校验对这个账本有读取权限，再记下来。每个用户只有一行（决策 05）： 第一次选择是插入，再次选择是更新已有那一行，不另插一行。
   *
   * @param userId 当前的用户
   * @param ledgerId 要选中的账本
   * @return 记下的账本的标识
   */
  @Transactional
  public UUID select(UUID userId, UUID ledgerId) {
    access.requireAccess(userId, ledgerId, LedgerPermission.READ);
    LedgerSelection selection =
        selections
            .findByUserId(userId)
            .map(existing -> {
              existing.pointTo(ledgerId);
              return existing;
            })
            .orElseGet(() -> LedgerSelection.of(idGenerator.next(), userId, ledgerId));
    return selections.save(selection).getLedgerId();
  }

  /**
   * 当前选中的账本（FS-ACC-07 第 2 步）：没记下，或者记下的账本现在访问不了， 返回这个人的个人账本（LGR-U04）。个人账本一定有——注册时就建好了（FS-ACC-02 第 1
   * 步）； 真的没有说明数据出了问题，按预料之外的错误处理。
   *
   * @param userId 当前的用户
   * @return 当前选中的账本的标识
   */
  @Transactional(readOnly = true)
  public UUID current(UUID userId) {
    Optional<UUID> remembered = selections.findByUserId(userId).map(LedgerSelection::getLedgerId);
    if (remembered.isPresent() && canRead(userId, remembered.get())) {
      return remembered.get();
    }
    return personalLedgerId(userId);
  }

  /**
   * 对记下的账本做不抛异常的访问判定，口径和 {@link LedgerAccessService#requireAccess} 一致： 账本不存在、没有角色、角色不够都算访问不了。
   *
   * <p>不直接调 requireAccess 再接住异常，是因为“现在访问不了”在这里是预期中的分支， 而在同一个事务里捕获另一个事务方法抛出的异常，会把当前事务标记成
   * rollback-only， 方法结束时整个事务以 {@code UnexpectedRollbackException} 收场。
   */
  private boolean canRead(UUID userId, UUID ledgerId) {
    return ledgers
        .findById(ledgerId)
        .map(ledger ->
            permissionMatrix.allows(
                ledger.getType(),
                access.roleOf(userId, ledgerId).orElse(null),
                LedgerPermission.READ))
        .orElse(false);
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
