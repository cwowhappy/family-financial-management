package io.github.cwowhappy.familyfinance.account.domain;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 手机号的值对象：只收中国大陆的 11 位号码，规范形式是 E.164（{@code +86} 加 11 位）（设计 1.2.1 节）。
 *
 * <p>{@link #of} 只收去空白后整体匹配 {@code 1[3-9]\d{9}} 的 11 位；{@link #ofE164} 只收恰好 {@code +86} 加 11
 * 位，互相不放宽。接口层的拦截用请求对象上的 {@code @NotBlank} 加 {@code @Pattern}，这里只是领域内部的防线（绕过接口层的调用兜底）。
 *
 * <p>不引 libphonenumber（决策 05 的影响）：校验只有一条正则。
 */
public record PhoneNumber(String value) {

  /** 绑定时接受的格式：1 开头、第二位 3 到 9 的 11 位（需求第 5 条）。 */
  private static final Pattern RAW_FORMAT = Pattern.compile("1[3-9]\\d{9}");

  /** 库里存的规范形式：E.164，{@code +86} 加 11 位。 */
  private static final Pattern E164_FORMAT = Pattern.compile("\\+861[3-9]\\d{9}");

  /** 规范形式的国家码。 */
  private static final String COUNTRY_CODE = "+86";

  /** 校验并构造：不合法时抛出 {@link IllegalArgumentException}，存进对象里的值一律是 E.164 的规范形式。 */
  public static PhoneNumber of(String raw) {
    Objects.requireNonNull(raw, "手机号不能为空");
    String trimmed = raw.trim();
    if (!RAW_FORMAT.matcher(trimmed).matches()) {
      throw new IllegalArgumentException("手机号必须是 1 开头、第二位 3 到 9 的 11 位数字");
    }
    return new PhoneNumber(COUNTRY_CODE + trimmed);
  }

  /** 从库里的规范形式构造：只收恰好 {@code +86} 加 11 位（两个工厂互相不放宽，设计 1.3 节）。 */
  public static PhoneNumber ofE164(String raw) {
    Objects.requireNonNull(raw, "手机号不能为空");
    if (!E164_FORMAT.matcher(raw).matches()) {
      throw new IllegalArgumentException("手机号的规范形式必须是 +86 加 11 位数字");
    }
    return new PhoneNumber(raw);
  }

  /** 掩码：号码取前 3 后 4（安全与隐私规范第 6 章第 2 条），给审计和接口响应用。 */
  public String masked() {
    String local = value.substring(COUNTRY_CODE.length());
    return local.substring(0, 3) + "****" + local.substring(7);
  }

  /** 不输出号码的明文：日志、异常消息里出现手机号时天然是掩码（照 {@code SessionToken.toString} 的先例）。 */
  @Override
  public String toString() {
    return masked();
  }
}
