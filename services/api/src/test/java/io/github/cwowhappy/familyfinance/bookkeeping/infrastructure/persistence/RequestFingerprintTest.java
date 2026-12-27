package io.github.cwowhappy.familyfinance.bookkeeping.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.bookkeeping.domain.RequestFingerprint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * 请求指纹的单元测试（TXN-U14，设计 1.4 节第 2 步；接口设计第 6 章）：方法、路径、正文一起散列；正文能解析成 JSON
 * 时解析成树、对象的键按键名排序（嵌套的也一样）再序列化，键的顺序和空白不影响指纹；数组的顺序不调整；解析不了时对原文计算。 不连库。
 *
 * <p>测试里用裸的 {@link JsonMapper} 起一个 {@code ObjectMapper}：自动装配的实例只多注册了“小数输出成字符串”的模块 （{@code
 * config/JsonConfig}），它只影响 POJO 里 {@code BigDecimal} 字段的序列化，不影响树的序列化，指纹不受影响。
 *
 * <p>数值写法的实际行为（Jackson 3.1.9，解析成树再序列化，见任务报告）：{@code 12.50} 和 {@code 12.5} 解析出来都是双精度 12.5、序列化都是
 * {@code 12.5}，指纹相同；{@code 1e2} 序列化成 {@code 100.0}，和整数写法 {@code 100}
 * 的指纹不同。数值的写法没有做特别的规范化，这里把实际行为固定下来。
 */
class RequestFingerprintTest {

  private static final String PATH =
      "/api/v1/ledgers/01948a2b-7c11-7def-9c30-5f8e12345678/transactions";

  private final RequestFingerprint fingerprint =
      new JacksonRequestFingerprint(JsonMapper.builder().build());

  @Test
  @DisplayName("TXN-U14：同一个正文键的顺序不同，指纹相同；改一个字段，指纹不同")
  void sameContentDifferentKeyOrderSameFingerprintChangedFieldDifferent() {
    String first =
        fingerprint.of(
            "POST",
            PATH,
            "{\"type\":\"EXPENSE\",\"amount\":\"12.50\",\"accountId\":\"a1\",\"categoryId\":\"c1\"}");
    String second =
        fingerprint.of(
            "POST",
            PATH,
            "{\"categoryId\":\"c1\",\"accountId\":\"a1\",\"amount\":\"12.50\",\"type\":\"EXPENSE\"}");
    String changed =
        fingerprint.of(
            "POST",
            PATH,
            "{\"type\":\"EXPENSE\",\"amount\":\"13.00\",\"accountId\":\"a1\",\"categoryId\":\"c1\"}");

    assertThat(first).isEqualTo(second).isNotEqualTo(changed);
  }

  @Test
  @DisplayName("嵌套对象的键也按键名排序，空白和键的顺序都不影响指纹")
  void nestedObjectKeysSortedWhitespaceIgnored() {
    String compact = fingerprint.of("POST", PATH, "{\"outer\":{\"b\":1,\"a\":{\"d\":2,\"c\":3}}}");
    String spaced =
        fingerprint.of("POST", PATH, "{ \"outer\": { \"a\": { \"c\": 3, \"d\": 2 }, \"b\": 1 } }");

    assertThat(compact).isEqualTo(spaced);
  }

  @Test
  @DisplayName("数组的顺序不调整：元素顺序不同的数组指纹不同")
  void arrayOrderIsPreserved() {
    String first = fingerprint.of("POST", PATH, "{\"tags\":[\"x\",\"y\"]}");
    String second = fingerprint.of("POST", PATH, "{\"tags\":[\"y\",\"x\"]}");

    assertThat(first).isNotEqualTo(second);
  }

  @Test
  @DisplayName("方法、路径、正文三者任一不同，指纹就不同")
  void methodPathAndBodyAllParticipate() {
    String body = "{\"amount\":\"12.50\"}";
    String post = fingerprint.of("POST", PATH, body);
    String put = fingerprint.of("PUT", PATH, body);
    String otherPath =
        fingerprint.of(
            "POST", "/api/v1/ledgers/01948a2b-7c11-7def-9c30-5f8e12345679/transactions", body);
    String otherBody = fingerprint.of("POST", PATH, "{\"amount\":\"13.00\"}");

    assertThat(post)
        .as("方法和路径都在指纹里：这张表以后给别的接口复用时，同一个键不会被当成重复请求")
        .isNotIn(put, otherPath, otherBody);
  }

  @Test
  @DisplayName("指纹是小写的十六进制、64 个字符（列是 varchar(64)）")
  void fingerprintIsSixtyFourLowercaseHexChars() {
    String value = fingerprint.of("POST", PATH, "{\"amount\":\"12.50\"}");

    assertThat(value).matches("[0-9a-f]{64}");
  }

  @Test
  @DisplayName("解析不了的正文按原文参与计算：同样的原文指纹相同，不同的原文指纹不同")
  void unparseableBodyIsHashedVerbatim() {
    String first = fingerprint.of("POST", PATH, "这不是 JSON");
    String second = fingerprint.of("POST", PATH, "这不是 JSON");
    String different = fingerprint.of("POST", PATH, "这是另一段正文");

    assertThat(first).isEqualTo(second).isNotEqualTo(different);
  }

  @Test
  @DisplayName("数值写法的实际行为：12.50 和 12.5 的指纹相同（都规范化成 12.5），1e2 和 100 的指纹不同（100.0 和 100）")
  void numericLiteralFormsBehavior() {
    String halfUp = fingerprint.of("POST", PATH, "{\"amount\":12.50}");
    String half = fingerprint.of("POST", PATH, "{\"amount\":12.5}");
    String scientific = fingerprint.of("POST", PATH, "{\"amount\":1e2}");
    String integer = fingerprint.of("POST", PATH, "{\"amount\":100}");

    assertThat(halfUp).as("12.50 解析成双精度再序列化是 12.5").isEqualTo(half);
    assertThat(scientific).as("1e2 解析成双精度再序列化是 100.0，和整数的 100 不一样").isNotEqualTo(integer);
  }

  @Test
  @DisplayName("正文为空：null 和空串都按空正文算，指纹相同")
  void nullAndEmptyBodyAreTheSame() {
    String nullBody = fingerprint.of("POST", PATH, null);
    String emptyBody = fingerprint.of("POST", PATH, "");

    assertThat(nullBody).matches("[0-9a-f]{64}").isEqualTo(emptyBody);
  }
}
