package io.github.cwowhappy.familyfinance.bookkeeping;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateRepository;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryTemplateView;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.CategoryType;
import io.github.cwowhappy.familyfinance.support.AbstractIntegrationTest;
import io.github.cwowhappy.familyfinance.support.IntegrationTest;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * 预置分类的种子表 {@code category_templates}（迁移 V0007）。用例是 ACC-D09（迁移 V0007；总览 5.1 节；验收 24）， 见
 * test-cases/账号安全.md。
 *
 * <p>期望值在测试资源里照总览 5.1 节抄了一份（{@code expected-preset-categories.csv}），和迁移的种子互为核对。
 */
@IntegrationTest
class CategoryTemplateSeedTest extends AbstractIntegrationTest {

  /** 期望的行数：收入 24 行、支出 29 行（总览 5.1 节）。 */
  private static final int EXPECTED_INCOME = 24;

  private static final int EXPECTED_EXPENSE = 29;

  @Autowired private CategoryTemplateRepository templateRepository;

  @Test
  @DisplayName("种子表的 53 行和总览 5.1 节一致")
  void seedMatchesOverview() {
    // ACC-D09：逐行对照测试资源里的 CSV：类型、名称、两个标记；收入 24、支出 29
    List<CategoryTemplateView> rows = templateRepository.findAllOrdered();
    assertThat(rows).hasSize(EXPECTED_INCOME + EXPECTED_EXPENSE);
    assertThat(rows.stream().filter(row -> row.type() == CategoryType.INCOME))
        .hasSize(EXPECTED_INCOME);
    assertThat(rows.stream().filter(row -> row.type() == CategoryType.EXPENSE))
        .hasSize(EXPECTED_EXPENSE);

    // sort_order 按表里的顺序从 1 起（总览 5.1 节）：收入 1 到 24，支出 1 到 29
    assertThat(
            rows.stream()
                .filter(row -> row.type() == CategoryType.INCOME)
                .map(CategoryTemplateView::sortOrder)
                .sorted())
        .containsExactlyElementsOf(range(EXPECTED_INCOME));
    assertThat(
            rows.stream()
                .filter(row -> row.type() == CategoryType.EXPENSE)
                .map(CategoryTemplateView::sortOrder)
                .sorted())
        .containsExactlyElementsOf(range(EXPECTED_EXPENSE));

    // 逐行对照：收入在前（照总览里收入分类那张表），支出在后
    rows.sort(
        Comparator.comparing(
                (CategoryTemplateView row) -> row.type() == CategoryType.INCOME ? 0 : 1)
            .thenComparingInt(CategoryTemplateView::sortOrder));
    List<String[]> expected = readExpectedRows();
    assertThat(rows).hasSize(expected.size());
    for (int i = 0; i < expected.size(); i++) {
      CategoryTemplateView row = rows.get(i);
      String[] expectedRow = expected.get(i);
      assertThat(row.type().name()).isEqualTo(expectedRow[0]);
      assertThat(row.name()).isEqualTo(expectedRow[1]);
      assertThat(row.passiveIncome()).isEqualTo(Boolean.parseBoolean(expectedRow[2]));
      assertThat(row.principalFlow()).isEqualTo(Boolean.parseBoolean(expectedRow[3]));
    }
  }

  /** 1 到 n 的序列。 */
  private static List<Integer> range(int n) {
    List<Integer> values = new ArrayList<>(n);
    for (int i = 1; i <= n; i++) {
      values.add(i);
    }
    return values;
  }

  /** 期望清单的表头：先校验第一行就是它，之后的行全部当数据。 */
  private static final String EXPECTED_HEADER = "type,name,passive,principal";

  /** 读入期望的种子行：井号开头是注释，跳过；第一行是表头，校验它的内容，不对就断言失败。 */
  private static List<String[]> readExpectedRows() {
    var source =
        new InputStreamReader(
            Objects.requireNonNull(
                CategoryTemplateSeedTest.class.getResourceAsStream(
                    "/bookkeeping/expected-preset-categories.csv"),
                "预置分类的期望清单缺失"),
            StandardCharsets.UTF_8);
    try (BufferedReader reader = new BufferedReader(source)) {
      List<String> lines =
          reader.lines().filter(line -> !line.isBlank() && !line.startsWith("#")).toList();
      assertThat(lines).as("期望清单的第一行要是表头 %s", EXPECTED_HEADER).first().isEqualTo(EXPECTED_HEADER);
      return lines.stream().skip(1).map(line -> line.split(",")).toList();
    } catch (IOException e) {
      throw new IllegalStateException("预置分类的期望清单读取失败", e);
    }
  }
}
