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
 * 一本账本的分类最多几十个，内存里算足够快。哪些检查看状态，各自的方法注释写明：看状态的只有 {@link #checkParent}（父分类要状态正常，决策 17）、 {@link
 * #checkNoActiveChildren}（只数状态正常的下级）、 {@link #checkParentActive}（取消隐藏时父分类要状态正常）和 {@link
 * #checkMergeTarget}（目标要状态正常）；其余的不分状态——{@link #checkName} 里已隐藏的也占用名称，{@link #checkNoChildren} 和
 * {@link #withDescendants} 里已隐藏的也算下级。 沿父链、子树走的几处遍历都带着“访问过的标识”集合：有 {@link #checkParent}
 * 把守的写路径造不出父链成环的数据， 环只是防御性的缺口（评审修复时补的），走到访问过的地方就停，不死循环。
 */
public final class CategoryPolicyDomainService {

  /** 层级的上限：一级、二级、三级（需求 3、8；FS-TXN-02 异常第 1 条）。 */
  private static final int MAX_DEPTH = 3;

  /**
   * 挂父分类的检查（FS-TXN-02 处理逻辑第 3 步、异常第 1、2 条；验收 3、8）：父分类要在这个账本里、类型和本分类一致、状态是正常的（决策 17；F3-U02：
   * 前端的选择里没有已隐藏的分类，直接调接口才挂得上去，恢复的路径是先取消隐藏父分类）， 不能是本分类自己或它的下级，挂上去之后自己或自己的下级不超过三级 （需求
   * 8：改父分类造成超过三级的都阻止保存）。 不在账本里、类型不一致、已隐藏三种错因同一个码（设计 1.3 节的表），靠消息区分（决策 11）。
   *
   * <p>“不超过三级”看的是挂上去之后最深的一层：新父分类的层数加上本分类自己子树的高度—— 本分类带着下级挪动时，下级跟着往下走，只看新父分类的层数会漏掉 （评审修复：餐饮→早餐→豆浆
   * 挪到二级分类下面，豆浆 就成了第四级）。 挂成一级（{@code newParentId} 为 {@code null}）时没有父分类可查，也不做深度的判断—— 下级跟着上移，不会超过三级。
   *
   * @param category 要挂父分类的分类（新建的还没保存，标识不在账本的分类列表里）
   * @param newParentId 新的父分类的标识，挂成一级时传 {@code null}
   * @param ledgerCategories 这个账本的全部分类（含已隐藏的）
   */
  public void checkParent(Category category, UUID newParentId, List<Category> ledgerCategories) {
    Objects.requireNonNull(category, "分类不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    if (newParentId == null) {
      // 挂成一级：没有父分类可查（存在、类型、成环都无从谈起），一级的位置上下级跟着上移，不会超过三级
      return;
    }
    Category parent = byId(ledgerCategories, newParentId).orElse(null);
    if (parent == null || parent.getType() != category.getType()) {
      throw new CategoryException(
          CategoryErrorCode.CAT_PARENT_NOT_USABLE, "父分类要在同一个账本里，并且类型和本分类一致");
    }
    if (parent.getStatus() != CategoryStatus.ACTIVE) {
      throw new CategoryException(CategoryErrorCode.CAT_PARENT_NOT_USABLE, "父分类已隐藏，要选状态正常的分类");
    }
    if (newParentId.equals(category.getId())
        || isDescendantOf(category.getId(), newParentId, ledgerCategories)) {
      throw new CategoryException(CategoryErrorCode.CAT_PARENT_CYCLE, "父分类不能是本分类自己或它的下级");
    }
    if (depthOf(newParentId, ledgerCategories) + heightOfSubtree(category.getId(), ledgerCategories)
        > MAX_DEPTH) {
      throw new CategoryException(
          CategoryErrorCode.CAT_DEPTH_EXCEEDED, "分类最多三级，挂上去之后本分类或它的下级会超过三级");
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

  /** 一个分类在第几级，一级是 1（设计 1.2 节）：沿着父分类一路向上数。标识不在这一账本里时按一级算。 父链成环的数据走过访问过的标识就停（防御，见类注释），返回走到的那一层。 */
  public int depthOf(UUID categoryId, List<Category> ledgerCategories) {
    Objects.requireNonNull(categoryId, "分类的标识不能为空");
    Objects.requireNonNull(ledgerCategories, "账本的分类不能为空");
    int depth = 1;
    UUID current = categoryId;
    Set<UUID> visited = new HashSet<>();
    visited.add(current);
    Optional<UUID> parent = byId(ledgerCategories, current).flatMap(Category::getParentId);
    while (parent.isPresent() && visited.add(parent.get())) {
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

  /**
   * {@code categoryId} 是不是 {@code ancestorId} 的下级：沿着父分类一路向上找，找到它为止。
   * 父链成环的数据走过访问过的标识就停（防御，见类注释），停下来的地方不是 {@code ancestorId} 就不是下级。
   */
  private static boolean isDescendantOf(
      UUID ancestorId, UUID categoryId, List<Category> ledgerCategories) {
    Set<UUID> visited = new HashSet<>();
    UUID current = categoryId;
    while (current != null && !current.equals(ancestorId) && visited.add(current)) {
      current = byId(ledgerCategories, current).flatMap(Category::getParentId).orElse(null);
    }
    return current != null && current.equals(ancestorId);
  }

  /**
   * 分类自己子树的高度：叶子是 1，否则 1 加各个下级子树高度的最大值（挂父分类的深度检查用）。 标识不在这一账本里（新建的分类）时没有下级，高度是 1。
   * 子树成环的数据走过访问过的标识就停（防御，见类注释）。
   */
  private static int heightOfSubtree(UUID categoryId, List<Category> ledgerCategories) {
    Set<UUID> visited = new HashSet<>();
    visited.add(categoryId);
    return 1 + maxChildHeight(categoryId, ledgerCategories, visited);
  }

  /** 各下级子树高度的最大值，没有下级是 0；{@code visited} 由整棵子树的遍历共享，走过访问过的标识就停。 */
  private static int maxChildHeight(
      UUID categoryId, List<Category> ledgerCategories, Set<UUID> visited) {
    int maxHeight = 0;
    for (Category child : ledgerCategories) {
      if (categoryId.equals(child.getParentId().orElse(null)) && visited.add(child.getId())) {
        maxHeight =
            Math.max(maxHeight, 1 + maxChildHeight(child.getId(), ledgerCategories, visited));
      }
    }
    return maxHeight;
  }
}
