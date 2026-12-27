package io.github.cwowhappy.familyfinance.bookkeeping.domain.service;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.CategoryErrorCode;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.exception.CategoryException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * 分类的跨聚合规则（设计 1.2 节的规则表）：父分类能不能挂、重名、下级、合并的目标、下级的展开、层级和排序。 纯函数，不依赖 Spring，由 config/DomainConfig 装配成
 * bean（全局约束的分层一节）。
 *
 * <p>账本的分类由调用方一次读出来整份传入（{@code List<Category>}），方法里面不查库——
 * 一本账本的分类最多几十个，内存里算足够快。检查“能不能用”里不区分状态的地方都写明： {@code checkName} 和 {@link #withDescendants}
 * 不分状态（已隐藏的也占用名称、也是下级）， 其余的检查只看状态正常的。
 */
public final class CategoryPolicyDomainService {

  /** 层级的上限：一级、二级、三级（需求 3、8；FS-TXN-02 异常第 1 条）。 */
  private static final int MAX_DEPTH = 3;

  /**
   * 挂父分类的检查（FS-TXN-02 处理逻辑第 3 步、异常第 1、2 条；验收 3、8）：父分类要在这个账本里、类型和本分类一致， 不能是本分类自己或它的下级，挂上去之后不超过三级。
   * 三种错因同一个码（设计 1.3 节的表），靠消息区分（决策 11）。
   *
   * @param category 要挂父分类的分类（新建的还没保存，标识不在账本的分类列表里）
   * @param newParentId 新的父分类的标识
   * @param ledgerCategories 这个账本的全部分类（含已隐藏的）
   */
  public void checkParent(Category category, UUID newParentId, List<Category> ledgerCategories) {
    Objects.requireNonNull(category, "分类不能为空");
    Objects.requireNonNull(newParentId, "父分类的标识不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    Category parent = byId(ledgerCategories, newParentId).orElse(null);
    if (parent == null || parent.getType() != category.getType()) {
      throw new CategoryException(
          CategoryErrorCode.CAT_PARENT_NOT_USABLE, "父分类要在同一个账本里，并且类型和本分类一致");
    }
    if (newParentId.equals(category.getId())
        || isDescendantOf(category.getId(), newParentId, ledgerCategories)) {
      throw new CategoryException(CategoryErrorCode.CAT_PARENT_CYCLE, "父分类不能是本分类自己或它的下级");
    }
    if (depthOf(newParentId, ledgerCategories) >= MAX_DEPTH) {
      throw new CategoryException(CategoryErrorCode.CAT_DEPTH_EXCEEDED, "分类最多三级，不能再挂在第三级分类下面");
    }
  }

  /**
   * 重名的检查（FS-TXN-02 输入字段；FS-SET-02 异常；需求补充说明第 13 条；验收 2、8）： 同一个父分类（一级用空比）、同一类型下不重名，不分状态——已隐藏的也占用名称。
   * 自己不算重名（改名成原来的名字可以）。数据库的唯一索引 ux_categories_ledger_id_type_parent_id_name 兜底（设计 1.6 节）。
   */
  public void checkName(Category category, List<Category> ledgerCategories) {
    Objects.requireNonNull(category, "分类不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    Optional<UUID> parentId = category.getParentId();
    boolean duplicated =
        ledgerCategories.stream()
            .anyMatch(other ->
                !other.getId().equals(category.getId())
                    && other.getType() == category.getType()
                    && other.getParentId().equals(parentId)
                    && other.getName().equals(category.getName()));
    if (duplicated) {
      throw new CategoryException(CategoryErrorCode.CAT_NAME_DUPLICATE, "同一个父分类下已经有同名的分类，换一个名称");
    }
  }

  /** 隐藏和合并之前的检查（FS-TXN-02 处理逻辑第 4、5 步；验收 12、18）：没有状态正常的下级。已隐藏的下级不拦。 */
  public void checkNoActiveChildren(Category category, List<Category> ledgerCategories) {
    Objects.requireNonNull(category, "分类不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    boolean hasActiveChild =
        ledgerCategories.stream()
            .anyMatch(other ->
                other.getStatus() == CategoryStatus.ACTIVE
                    && category.getId().equals(other.getParentId().orElse(null)));
    if (hasActiveChild) {
      throw new CategoryException(CategoryErrorCode.CAT_HAS_CHILDREN, "还有状态正常的下级分类，先处理下级再隐藏");
    }
  }

  /** 删除之前的检查（验收 22；需求补充说明第 20 条）：没有任何状态的下级。 */
  public void checkNoChildren(Category category, List<Category> ledgerCategories) {
    Objects.requireNonNull(category, "分类不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    boolean hasChild =
        ledgerCategories.stream()
            .anyMatch(other -> category.getId().equals(other.getParentId().orElse(null)));
    if (hasChild) {
      throw new CategoryException(CategoryErrorCode.CAT_HAS_CHILDREN, "还有下级分类，先处理下级再删除");
    }
  }

  /** 取消隐藏之前的检查（验收 14）：父分类状态正常（一级分类不看）。父分类找不到时按已隐藏拦下（外键保证不会发生）。 */
  public void checkParentActive(Category category, List<Category> ledgerCategories) {
    Objects.requireNonNull(category, "分类不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    Optional<UUID> parentId = category.getParentId();
    if (parentId.isEmpty()) {
      return;
    }
    boolean parentActive =
        ledgerCategories.stream()
            .anyMatch(other ->
                other.getId().equals(parentId.get()) && other.getStatus() == CategoryStatus.ACTIVE);
    if (!parentActive) {
      throw new CategoryException(CategoryErrorCode.CAT_PARENT_HIDDEN, "父分类已隐藏，先取消隐藏父分类");
    }
  }

  /**
   * 合并目标的检查（FS-TXN-02 处理逻辑第 5 步；FS-SET-02 异常第 2 条；验收 16）：目标要在这个账本里、状态正常、类型和来源一致， 不能是来源自己或它的下级。 目标为
   * {@code null}（不存在）和不在这个账本里是同一种错；消息按错因各写一句（CAT-U10）。
   *
   * @param source 要被合并的来源分类
   * @param target 合并的目标，调用方没找到时传 {@code null}
   * @param ledgerCategories 这个账本的全部分类（含已隐藏的）
   */
  public void checkMergeTarget(Category source, Category target, List<Category> ledgerCategories) {
    Objects.requireNonNull(source, "来源分类不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    Category found = target == null ? null : byId(ledgerCategories, target.getId()).orElse(null);
    if (found == null) {
      throw new CategoryException(
          CategoryErrorCode.CAT_MERGE_TARGET_INVALID, "合并的目标不在这个账本里，要选同一个账本里的分类");
    }
    if (found.getStatus() != CategoryStatus.ACTIVE) {
      throw new CategoryException(CategoryErrorCode.CAT_MERGE_TARGET_INVALID, "合并的目标已隐藏，要选状态正常的分类");
    }
    if (found.getType() != source.getType()) {
      throw new CategoryException(
          CategoryErrorCode.CAT_MERGE_TARGET_INVALID, "合并的目标和来源的类型不一致，要选同一类型的分类");
    }
    if (found.getId().equals(source.getId())) {
      throw new CategoryException(
          CategoryErrorCode.CAT_MERGE_TARGET_INVALID, "合并的目标不能是来源自己，要选别的分类");
    }
    if (isDescendantOf(source.getId(), found.getId(), ledgerCategories)) {
      throw new CategoryException(
          CategoryErrorCode.CAT_MERGE_TARGET_INVALID, "合并的目标不能是来源的下级，要选上级或平级的分类");
    }
  }

  /**
   * 把选中的分类展开成它们和它们的全部下级（FS-TXN-05 输入字段“分类”；验收 36）：已隐藏的下级也算。 标识不在这一账本里的照原样留在结果里——选了别的账本的分类标识时，
   * 展开后只有它自己，按它查流水查不到，不报错（设计 1.4 节）。
   */
  public Set<UUID> withDescendants(Set<UUID> selected, List<Category> ledgerCategories) {
    Objects.requireNonNull(selected, "选中的分类不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    Set<UUID> result = new HashSet<>(selected);
    boolean expanded = true;
    while (expanded) {
      expanded = false;
      for (Category category : ledgerCategories) {
        if (category.getParentId().isPresent()
            && result.contains(category.getParentId().get())
            && result.add(category.getId())) {
          expanded = true;
        }
      }
    }
    return result;
  }

  /** 一个分类在第几级，一级是 1（设计 1.2 节）：沿着父分类一路向上数。标识不在这一账本里时按一级算。 */
  public int depthOf(UUID categoryId, List<Category> ledgerCategories) {
    Objects.requireNonNull(categoryId, "分类的标识不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    int depth = 1;
    UUID current = categoryId;
    Optional<UUID> parent = byId(ledgerCategories, current).flatMap(Category::getParentId);
    while (parent.isPresent()) {
      depth++;
      current = parent.get();
      parent = byId(ledgerCategories, current).flatMap(Category::getParentId);
    }
    return depth;
  }

  /**
   * 新建或挪动时的排序（FS-TXN-02 处理逻辑第 2、3 步；验收 5、9）：同类型、同父分类（一级用空比）里现有排序的最大值加 1， 没有时是 1。在读出来的列表里内存算 （设计第 5
   * 章第 3 条：不用数据库的聚合查询）。
   */
  public int nextSortOrder(Category category, List<Category> ledgerCategories) {
    Objects.requireNonNull(category, "分类不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    Optional<UUID> parentId = category.getParentId();
    return ledgerCategories.stream()
            .filter(other ->
                other.getType() == category.getType() && other.getParentId().equals(parentId))
            .mapToInt(Category::getSortOrder)
            .max()
            .orElse(0)
        + 1;
  }

  /** 按标识找账本里的分类，找不到时为空。 */
  private static Optional<Category> byId(List<Category> ledgerCategories, UUID id) {
    return ledgerCategories.stream().filter(c -> c.getId().equals(id)).findFirst();
  }

  /** {@code categoryId} 是不是 {@code ancestorId} 的下级：沿着父分类一路向上找，找到它为止。 */
  private static boolean isDescendantOf(
      UUID ancestorId, UUID categoryId, List<Category> ledgerCategories) {
    UUID current = categoryId;
    while (current != null && !current.equals(ancestorId)) {
      current = byId(ledgerCategories, current).flatMap(Category::getParentId).orElse(null);
    }
    return current != null;
  }
}
