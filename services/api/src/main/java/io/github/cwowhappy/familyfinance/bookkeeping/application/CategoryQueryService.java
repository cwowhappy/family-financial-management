package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.ledger.application.LedgerAccessService;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 分类的只读查询（设计 2.2 节的 {@code GET /categories}）：记账表单的分类选项。 分类的管理接口到 F-003（FS-TXN-02），这个 feature
 * 只有这一个只读的用例。
 *
 * <p>每个接口都先过 {@link LedgerAccessService} 的统一校验（GR-02、GR-03；设计 2.5 节）： 读的用 {@code READ}。事务的边界在公开方法上
 * （代码规范 3.8），查询是只读的。
 */
@Service
public class CategoryQueryService {

  private final CategoryRepository categories;

  private final LedgerAccessService ledgerAccess;

  public CategoryQueryService(CategoryRepository categories, LedgerAccessService ledgerAccess) {
    this.categories = categories;
    this.ledgerAccess = ledgerAccess;
  }

  /**
   * 一个账本里没有隐藏的分类（BR-09；设计 2.2 节）：只给状态正常的（隐藏是 F-003 的功能， 隐藏后不出现在记账的分类选择里，FS-TXN-02 处理逻辑第 4 步）。 排序照
   * {@code findAllByLedgerId} 现在的做法：类型按枚举的声明顺序（收入在前），同一类型里按 {@code sortOrder}。
   *
   * @param userId 当前的用户（Controller 从会话里取）
   * @param ledgerId 归属的账本，从路径里取
   * @return 分类，按类型和排序排好
   */
  @Transactional(readOnly = true)
  public List<CategoryResponse> listActive(UUID userId, UUID ledgerId) {
    ledgerAccess.requireRead(userId, ledgerId);
    return categories.findAllByLedgerIdAndStatus(ledgerId, CategoryStatus.ACTIVE).stream()
        .map(CategoryResponse::of)
        .toList();
  }
}
