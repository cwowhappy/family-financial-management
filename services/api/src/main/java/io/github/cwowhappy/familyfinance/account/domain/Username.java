package io.github.cwowhappy.familyfinance.account.domain;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 用户名的值对象：字母、数字、下划线，以字母开头，3 到 32 个字符（Q-36 默认处理第 1 条）。
 *
 * <p>不区分大小写：统一转成小写保存和比较。
 */
public record Username(String value) {

  /** 注册时接受的格式；保存之前会转成小写。 */
  private static final Pattern RAW_FORMAT = Pattern.compile("^[A-Za-z][A-Za-z0-9_]{2,31}$");

  /** 校验并构造：不合法时抛出 {@link IllegalArgumentException}，存进对象里的值一律是小写。 */
  public static Username of(String raw) {
    Objects.requireNonNull(raw, "用户名不能为空");
    if (!RAW_FORMAT.matcher(raw).matches()) {
      throw new IllegalArgumentException("用户名必须是 3 到 32 个字符，字母、数字、下划线，以字母开头");
    }
    return new Username(raw.toLowerCase(Locale.ROOT));
  }
}
