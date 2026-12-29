package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * 系统代建的行按预置行找分类（F-005 决策 18；设计 1.4.2 节“系统代建的行怎么找分类”）：手续费（{@link #FEE_TEMPLATE_ID}）和汇兑收益、汇兑损失（后两个
 * Task 5 用）要落在预置的三个分类上， 而分类在 F-003 里可以改名、隐藏、合并、删除，按名字找会落空。三条规则：
 *
 * <ol>
 *   <li>先按 {@code categories.template_id}（复制时写入的链接，改名了也认得）；找不到再按 {@code (type, name)}
 *       的一级分类（回填之前就改了名的老账本）；都没有就由调用方在同一个事务里按预置行补建一个一级分类（被合并或删除了的情形）——补建的时机由调用方定， 这里只提供 {@link
 *       #createFromTemplate}，不做“找不到就补建”的合并方法。
 *   <li>找到但已隐藏的照用：隐藏只是不出现在选项里，系统代建的行不受“分类要状态正常”那条限制 （{@code TransactionPolicy} 对用户选的分类照旧拦）；所以
 *       {@link #find} 不看状态。
 *   <li>三个预置行的标识写死成常量（对着 V0007 核过）：种子行的标识是迁移写死的固定值。
 * </ol>
 *
 * <p>并发的两次补建撞唯一索引时后一个会是 500：窗口是“同一个账本、同一笔预置分类、被删之后的第一笔”， 很窄，M1 不处理。
 */
@Component
public class PresetCategoryLocator {

  /** 预置行“手续费”（支出，V0007 的固定标识）：勾选“把差额记一笔手续费”时找它。 */
  public static final UUID FEE_TEMPLATE_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000040");

  /** 预置行“汇兑收益”（收入，V0007 的固定标识）：跨币种转账的收益行落它（Task 5 用）。 */
  public static final UUID EXCHANGE_GAIN_TEMPLATE_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000023");

  /** 预置行“汇兑损失”（支出，V0007 的固定标识）：跨币种转账的损失行落它（Task 5 用）。 */
  public static final UUID EXCHANGE_LOSS_TEMPLATE_ID =
      UUID.fromString("00000000-0000-0000-0000-000000000052");

  private final CategoryRepository categories;

  private final CategoryTemplateRepository templates;

  private final UuidV7Generator idGenerator;

  public PresetCategoryLocator(
      CategoryRepository categories,
      CategoryTemplateRepository templates,
      UuidV7Generator idGenerator) {
    this.categories = categories;
    this.templates = templates;
    this.idGenerator = idGenerator;
  }

  /**
   * 只查不建：先按 {@code template_id}，再按 {@code (type, name)} 的一级分类；都不在是空。
   * 状态不看（隐藏的照用：系统代建的行不受“分类要状态正常”那条限制）。
   *
   * @param ledgerId 归属的账本
   * @param templateId 预置行的固定标识（{@link #FEE_TEMPLATE_ID} 等）
   * @param type 分类的类型（要和预置行的一致）
   * @param name 预置行的名称（按名字兜底的老账本用）
   */
  public Optional<Category> find(UUID ledgerId, UUID templateId, CategoryType type, String name) {
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(templateId, "预置行的标识不能为空");
    Objects.requireNonNull(type, "分类的类型不能为空");
    Objects.requireNonNull(name, "预置行的名称不能为空");
    Optional<Category> byLink = categories.findByLedgerIdAndTemplateId(ledgerId, templateId);
    if (byLink.isPresent()) {
      return byLink;
    }
    return categories.findTopLevelByLedgerIdAndTypeAndName(ledgerId, type, name);
  }

  /**
   * 按预置行补建一个一级分类（照 {@code Category.copyOfTemplate}：预置标记为真、状态正常、 {@code templateId}
   * 写入），保存并返回。调用方负责补建的时机（先锁分类、再补建，F-005 补充说明第 11 条的锁次序）。
   *
   * @throws IllegalStateException 种子行找不到——三个标识写死且由迁移预置，取不到是程序错误，不是用户的业务错误
   */
  public Category createFromTemplate(UUID ledgerId, UUID templateId, Instant now) {
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(templateId, "预置行的标识不能为空");
    Objects.requireNonNull(now, "当前时间不能为空");
    CategoryTemplateView template =
        templates
            .findById(templateId)
            .orElseThrow(() -> new IllegalStateException("预置分类的种子行不在，是程序错误：" + templateId));
    return categories.save(Category.copyOfTemplate(idGenerator.next(), ledgerId, template, now));
  }
}
