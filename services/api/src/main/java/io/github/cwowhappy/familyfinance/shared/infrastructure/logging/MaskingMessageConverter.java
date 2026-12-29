package io.github.cwowhappy.familyfinance.shared.infrastructure.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 日志消息的手机号掩码规则（安全设计第 7 章第 3 条；设计 5.4 节）：把消息里形如手机号的片段替换成掩码， 是 {@code PhoneNumber.toString()}
 * 之外的兜底——没经过值对象的 11 位和 {@code +86} 开头两种形态也掩掉。
 *
 * <p>替换保留国家码和号码的前 3 后 4：{@code 13812345678} → {@code 138****5678}，{@code +8613812345678} → {@code
 * +86138****5678}。正则的前后界（{@code (?<!\d)}、{@code (?!\d)}）挡住更长的数字串（12 位的 {@code 113812345678} 里的
 * {@code 13812345678} 不替换）和更短的串。由 logback-spring.xml 的 {@code conversionRule} 注册成 {@code maskMsg}。
 */
public class MaskingMessageConverter extends MessageConverter {

  /** 11 位本体和 E.164 两种形态合成的一条：{@code (?<!\d)(\+86)?1[3-9]\d{9}(?!\d)}。 */
  private static final Pattern PHONE = Pattern.compile("(?<!\\d)(\\+86)?1[3-9]\\d{9}(?!\\d)");

  private static final String MASK = "****";

  private static final String COUNTRY_CODE = "+86";

  @Override
  public String convert(ILoggingEvent event) {
    return mask(event.getFormattedMessage());
  }

  /** 掩掉消息里形如手机号的片段（包私有给单元测试用）。 */
  static String mask(String message) {
    Matcher matcher = PHONE.matcher(message);
    StringBuilder masked = new StringBuilder();
    while (matcher.find()) {
      matcher.appendReplacement(masked, Matcher.quoteReplacement(maskOf(matcher.group())));
    }
    matcher.appendTail(masked);
    return masked.toString();
  }

  /** 保留国家码和号码的前 3 后 4。 */
  private static String maskOf(String matched) {
    boolean withCountryCode = matched.startsWith("+86");
    String local = withCountryCode ? matched.substring(3) : matched;
    return (withCountryCode ? COUNTRY_CODE : "")
        + local.substring(0, 3)
        + MASK
        + local.substring(7);
  }
}
