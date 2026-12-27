package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.RequestFingerprint;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * 请求指纹的实现：正文用自动装配的 Jackson（{@code ObjectMapper}，{@code config/JsonConfig}）解析成树、
 * 对象的键按键名排序（嵌套的也一样）再序列化，方法和路径原样参与，三项用换行分隔一起算 SHA-256（设计 1.4 节第 2 步）。 解析不了的正文对原文计算。
 *
 * <p>数值的写法不做特别的规范化，这个版本（Jackson 3.1.9）的实际行为是：解析成树时小数变成双精度节点， {@code 12.50} 和 {@code 12.5} 序列化之后都是
 * {@code 12.5}，指纹相同；{@code 1e2} 序列化成 {@code 100.0}， 和整数写法 {@code 100} 的指纹不同。空白和对象键的顺序不影响指纹，数组顺序影响。
 *
 * <p>三项用换行分隔不会有歧义：方法和路径里不会有换行，序列化之后的 JSON 里控制字符都被转义；三项里只有“解析不了、按原文计算”的正文可能含换行，
 * 而前两个换行的位置是确定的，剩下的全是正文。对象里重复的键按 Jackson 的规则后写的覆盖先写的，和接口解析正文时的结果一致。
 */
@Component
class JacksonRequestFingerprint implements RequestFingerprint {

  /** 三项拼在一起时的分隔符用换行：避免“路径的结尾和正文的开头”拼在一起产生别的意思。 */
  private static final String SEPARATOR = "\n";

  private final ObjectMapper objectMapper;

  JacksonRequestFingerprint(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public String of(String method, String path, String jsonBody) {
    return sha256Hex(method + SEPARATOR + path + SEPARATOR + normalizedBody(jsonBody));
  }

  /**
   * 正文规范化：能解析成 JSON 时，解析成树、对象的键按键名排序（嵌套的也一样）再序列化，键的顺序和空白不影响结果； 数组的顺序不调整；解析不了时原样返回。null
   * 和空白都当空正文（记一笔和转账的正文永远有，这里只是兜底）。
   */
  private String normalizedBody(String jsonBody) {
    if (jsonBody == null || jsonBody.isBlank()) {
      return "";
    }
    try {
      return objectMapper.writeValueAsString(sortedObjectKeys(objectMapper.readTree(jsonBody)));
    } catch (JacksonException notJson) {
      return jsonBody;
    }
  }

  /** 返回一棵对象的键都排好序的树（嵌套的也一样）；数组的顺序不调整，数组里的元素照样递归处理。 */
  private JsonNode sortedObjectKeys(JsonNode node) {
    if (node instanceof ObjectNode object) {
      ObjectNode sorted = JsonNodeFactory.instance.objectNode();
      List<Map.Entry<String, JsonNode>> entries = new ArrayList<>(object.properties());
      entries.sort(Map.Entry.comparingByKey());
      for (Map.Entry<String, JsonNode> entry : entries) {
        sorted.set(entry.getKey(), sortedObjectKeys(entry.getValue()));
      }
      return sorted;
    }
    if (node instanceof ArrayNode array) {
      ArrayNode normalized = JsonNodeFactory.instance.arrayNode();
      for (JsonNode child : array) {
        normalized.add(sortedObjectKeys(child));
      }
      return normalized;
    }
    return node;
  }

  /** SHA-256 的小写十六进制（64 个字符）。 */
  private static String sha256Hex(String input) {
    byte[] hash = sha256(input.getBytes(StandardCharsets.UTF_8));
    StringBuilder hex = new StringBuilder(hash.length * 2);
    for (byte b : hash) {
      hex.append(Character.forDigit((b >> 4) & 0xF, 16));
      hex.append(Character.forDigit(b & 0xF, 16));
    }
    return hex.toString();
  }

  private static byte[] sha256(byte[] input) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(input);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 摘要算法不可用", e);
    }
  }
}
