package io.github.cwowhappy.familyfinance.shared.api;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * OpenAPI 契约的比对（决策 09）：导出的文件和接口服务生成的文档都解析成 JSON、按键排序之后比较， 报出第一处不同的路径。
 *
 * <p>两份文档都走同一套「按键排序、两格缩进」的规整，比的是内容而不是字面的格式。
 */
public final class OpenApiFile {

  /** 比对不一致时的说明：带第一处不同的路径和重新导出的命令（API-C02）。 */
  public static final String DRIFT_HINT =
      "OpenAPI 文件和接口服务生成的文档不一致，第一处不同在 %s。运行 ./gradlew exportOpenApi 重新导出。";

  /** 导出的文件：相对测试的工作目录（services/api）。 */
  private static final Path FILE = Path.of("openapi.json");

  private static final JsonMapper CANONICAL =
      JsonMapper.builder()
          .enable(SerializationFeature.INDENT_OUTPUT)
          .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
          .build();

  private OpenApiFile() {}

  /** 读导出的文件；文件还没有时给出能直接照做的提示。 */
  public static String read() {
    try {
      return Files.readString(FILE);
    } catch (IOException e) {
      throw new UncheckedIOException(
          "读不到 " + FILE.toAbsolutePath() + "：先运行 ./gradlew exportOpenApi", e);
    }
  }

  /** 把生成的文档写进导出的文件（重新导出时用）。 */
  public static void write(String generatedJson) {
    try {
      Files.writeString(FILE, sorted(generatedJson) + "\n");
    } catch (IOException e) {
      throw new UncheckedIOException("写不了 " + FILE.toAbsolutePath(), e);
    }
  }

  /** 解析成 JSON、按键排序、两格缩进：比对的规整形式。 */
  public static String sorted(String json) {
    Map<String, Object> tree = CANONICAL.readValue(json, new TypeReference<>() {});
    return CANONICAL.writeValueAsString(tree);
  }

  /** 两份文档第一处不同的路径（例如 {@code paths./api/v1/health.get.summary}）；一致时是 empty。 */
  public static Optional<String> firstDifference(String expectedJson, String actualJson) {
    return compare(readTree(expectedJson), readTree(actualJson), "");
  }

  private static Map<String, Object> readTree(String json) {
    return CANONICAL.readValue(json, new TypeReference<>() {});
  }

  private static Optional<String> compare(Object expected, Object actual, String path) {
    if (expected instanceof Map<?, ?> expectedMap && actual instanceof Map<?, ?> actualMap) {
      Set<String> keys = new LinkedHashSet<>();
      for (Map.Entry<?, ?> entry : expectedMap.entrySet()) {
        keys.add(String.valueOf(entry.getKey()));
      }
      for (Map.Entry<?, ?> entry : actualMap.entrySet()) {
        keys.add(String.valueOf(entry.getKey()));
      }
      for (String key : keys) {
        Optional<String> difference =
            compare(
                expectedMap.get(key), actualMap.get(key), key.isEmpty() ? path : child(path, key));
        if (difference.isPresent()) {
          return difference;
        }
      }
      return Optional.empty();
    }
    if (expected instanceof List<?> expectedList && actual instanceof List<?> actualList) {
      int shared = Math.min(expectedList.size(), actualList.size());
      for (int i = 0; i < shared; i++) {
        Optional<String> difference =
            compare(expectedList.get(i), actualList.get(i), path + "[" + i + "]");
        if (difference.isPresent()) {
          return difference;
        }
      }
      if (expectedList.size() != actualList.size()) {
        return Optional.of(path + "（长度 " + expectedList.size() + " != " + actualList.size() + "）");
      }
      return Optional.empty();
    }
    if (expected == null && actual == null) {
      return Optional.empty();
    }
    if (expected == null || actual == null || !expected.equals(actual)) {
      return Optional.of(path);
    }
    return Optional.empty();
  }

  private static String child(String path, String key) {
    return path.isEmpty() ? key : path + "." + key;
  }
}
