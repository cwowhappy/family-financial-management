package io.github.cwowhappy.familyfinance.bookkeeping.application;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 预置分类复制到账本的应用服务：创建账本时把种子表 {@code category_templates} 的 53 行复制成这个账本的一级分类（设计 1.4 节）。
 *
 * <p>和建账本在同一个事务里（BR-09，由创建账本的应用服务编排）：这里用默认的传播行为，加入外层事务， 复制失败时整个注册用例一起回滚。
 */
@Service
public class CategorySetupService {

  private final CategoryTemplateRepository templates;

  private final CategoryRepository categories;

  private final UuidV7Generator idGenerator;

  public CategorySetupService(
      CategoryTemplateRepository templates,
      CategoryRepository categories,
      UuidV7Generator idGenerator) {
    this.templates = templates;
    this.categories = categories;
    this.idGenerator = idGenerator;
  }

  /**
   * 把全部预置分类复制进指定的账本（BR-09）：读出 53 行种子，逐行生成新的标识（决策 13）， 一次批量写入，都是一级分类、预置标记为真、创建人为空。
   *
   * @param ledgerId 归属的账本
   * @param now 复制的时刻（调用方创建账本的那个时刻，BR-09 的同一个事务里）
   */
  @Transactional
  public void copyPresetCategories(UUID ledgerId, Instant now) {
    Objects.requireNonNull(ledgerId, "归属的账本不能为空");
    Objects.requireNonNull(now, "复制的时刻不能为空");
    List<CategoryTemplateView> seeds = templates.findAllOrdered();
    List<Category> copied = new ArrayList<>(seeds.size());
    for (CategoryTemplateView template : seeds) {
      copied.add(Category.copyOfTemplate(idGenerator.next(), ledgerId, template, now));
    }
    categories.saveAll(copied);
  }
}
