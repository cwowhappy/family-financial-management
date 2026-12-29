package io.github.cwowhappy.familyfinance.bookkeeping.application;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.Category;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryStatus;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.shared.domain.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 预置分类复制到账本的服务。用例是 LGR-U06（设计 1.4；决策 13；BR-09），见 test-cases/个人账本.md。
 *
 * <p>仓储用替身，不连数据库。
 */
class CategorySetupServiceTest {

  /** 用例里的 T0。 */
  private static final Instant T0 = Instant.parse("2026-06-01T00:00:00Z");

  @Test
  @DisplayName("一次批量写入 53 行，标识都是新的")
  void copiesAllTemplatesInOneBatchWithFreshIds() {
    // LGR-U06：种子表的替身有 53 行（收入 24、支出 29，标记和排序参差取值），断言批量写入的内容逐行一致
    List<CategoryTemplateView> seeds = new ArrayList<>();
    for (int i = 1; i <= 24; i++) {
      seeds.add(
          new CategoryTemplateView(
              UUID.fromString("00000000-0000-0000-0000-000000000001"),
              CategoryType.INCOME,
              "收入分类" + i,
              i % 4 == 0,
              i % 5 == 0,
              i));
    }
    for (int i = 1; i <= 29; i++) {
      seeds.add(
          new CategoryTemplateView(
              UUID.fromString("00000000-0000-0000-0000-000000000001"),
              CategoryType.EXPENSE,
              "支出分类" + i,
              false,
              i % 3 == 0,
              i));
    }
    StubTemplateRepository templates = new StubTemplateRepository(seeds);
    RecordingCategoryRepository categories = new RecordingCategoryRepository();
    CategorySetupService service =
        new CategorySetupService(
            templates, categories, new UuidV7Generator(Clock.fixed(T0, ZoneOffset.UTC)));
    UUID ledgerId = UUID.randomUUID();

    service.copyPresetCategories(ledgerId, T0);

    // 一次批量写入：saveAll 恰好调用一次，53 行，顺序和种子一致
    assertThat(categories.calls).isEqualTo(1);
    assertThat(categories.saved).hasSize(seeds.size());
    // 标识都是新的：非空且互不相同
    Set<UUID> ids = new HashSet<>();
    for (Category category : categories.saved) {
      assertThat(category.getId()).isNotNull();
      ids.add(category.getId());
    }
    assertThat(ids).hasSize(categories.saved.size());
    // 每一行：账本是传入的，一级分类，预置标记为真、状态正常、创建人为空，其余字段和种子一致
    for (int i = 0; i < categories.saved.size(); i++) {
      Category category = categories.saved.get(i);
      CategoryTemplateView template = seeds.get(i);
      assertThat(category.getLedgerId()).isEqualTo(ledgerId);
      assertThat(category.getParentId()).isEmpty();
      assertThat(category.isPreset()).isTrue();
      assertThat(category.getStatus()).isEqualTo(CategoryStatus.ACTIVE);
      assertThat(category.getCreatedBy()).isEmpty();
      assertThat(category.getIcon()).isEmpty();
      assertThat(category.getType()).isEqualTo(template.type());
      assertThat(category.getName()).isEqualTo(template.name());
      assertThat(category.isPassiveIncome()).isEqualTo(template.passiveIncome());
      assertThat(category.isPrincipalFlow()).isEqualTo(template.principalFlow());
      assertThat(category.getSortOrder()).isEqualTo(template.sortOrder());
      // 传入的时刻顺着调用链写进了每一行
      assertThat(category.getCreatedAt()).isEqualTo(T0);
      assertThat(category.getUpdatedAt()).isEqualTo(T0);
    }
  }

  /** 种子表的替身：返回构造时给定的行。 */
  private static final class StubTemplateRepository implements CategoryTemplateRepository {

    private final List<CategoryTemplateView> seeds;

    StubTemplateRepository(List<CategoryTemplateView> seeds) {
      this.seeds = List.copyOf(seeds);
    }

    @Override
    public List<CategoryTemplateView> findAllOrdered() {
      return seeds;
    }

    @Override
    public Optional<CategoryTemplateView> findById(UUID id) {
      return seeds.stream().filter(seed -> seed.id().equals(id)).findFirst();
    }
  }

  /** 分类仓储的替身：只记录 saveAll 的调用。 */
  private static final class RecordingCategoryRepository implements CategoryRepository {

    private int calls;

    private List<Category> saved = List.of();

    @Override
    public List<Category> saveAll(List<Category> rows) {
      calls++;
      saved = List.copyOf(rows);
      return rows;
    }

    @Override
    public Category save(Category category) {
      throw new UnsupportedOperationException("这个用例用不到单个保存");
    }

    @Override
    public List<Category> findAllByLedgerId(UUID ledgerId) {
      return List.of();
    }

    @Override
    public List<Category> findAllByLedgerIdAndStatus(UUID ledgerId, CategoryStatus status) {
      return List.of();
    }

    @Override
    public Optional<Category> findByLedgerIdAndId(UUID ledgerId, UUID id) {
      return Optional.empty();
    }

    @Override
    public Optional<Category> findByLedgerIdAndTemplateId(UUID ledgerId, UUID templateId) {
      return Optional.empty();
    }

    @Override
    public Optional<Category> findTopLevelByLedgerIdAndTypeAndName(
        UUID ledgerId, CategoryType type, String name) {
      return Optional.empty();
    }

    @Override
    public List<Category> findAllForUpdate(UUID ledgerId, java.util.Collection<UUID> ids) {
      throw new UnsupportedOperationException("这个用例用不到行锁");
    }

    @Override
    public void delete(Category category) {
      throw new UnsupportedOperationException("这个用例用不到删除");
    }

    @Override
    public int deleteAllByLedgerId(UUID ledgerId) {
      throw new UnsupportedOperationException("这个用例用不到按账本清数据");
    }
  }
}
