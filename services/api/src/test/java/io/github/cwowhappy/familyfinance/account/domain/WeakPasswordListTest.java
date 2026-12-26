package io.github.cwowhappy.familyfinance.account.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 内置的常见弱口令清单（设计 1.2 节）。用例是 ACC-U22，见 test-cases/账号安全.md。 */
class WeakPasswordListTest {

  @Test
  @DisplayName("清单每一行不短于 8 位、是小写、不重复")
  void linesAreLongEnoughLowercaseAndDistinct() {
    // ACC-U22（设计 1.2 节）
    List<String> lines = readWeakPasswords();

    assertThat(lines).isNotEmpty();
    assertThat(lines)
        .allSatisfy(line -> {
          assertThat(line.codePointCount(0, line.length())).isGreaterThanOrEqualTo(8);
          assertThat(line).isEqualTo(line.toLowerCase(Locale.ROOT));
        });
    Set<String> distinct = new HashSet<>(lines);
    assertThat(distinct).hasSize(lines.size());
  }

  /** 读入清单里的口令，跳过第一行的来源说明（井号开头）。 */
  private static List<String> readWeakPasswords() {
    var source =
        new InputStreamReader(
            Objects.requireNonNull(
                WeakPasswordListTest.class.getResourceAsStream("/account/weak-passwords.txt"),
                "弱口令清单缺失"),
            StandardCharsets.UTF_8);
    try (BufferedReader reader = new BufferedReader(source)) {
      return reader.lines().filter(line -> !line.startsWith("#")).toList();
    } catch (IOException e) {
      throw new IllegalStateException("弱口令清单读取失败", e);
    }
  }
}
