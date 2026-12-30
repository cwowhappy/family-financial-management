package io.github.cwowhappy.familyfinance.shared.infrastructure.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.LoggingEvent;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;

/** 日志的手机号掩码转换规则。用例是 ENC-U07（需求第 37 条；安全设计第 7 章第 3 条；设计 5.4 节），见 test-cases/加密与盲索引.md。 */
class MaskingMessageConverterTest {

  private final MaskingMessageConverter converter = new MaskingMessageConverter();

  @ParameterizedTest(name = "{0}")
  @MethodSource("maskingSamples")
  @DisplayName("消息里形如手机号的片段替换成掩码：11 位和 +86 开头都盖住，前 3 后 4（ENC-U07）")
  void masksPhoneNumbersInTheMessage(String label, String message, String expected) {
    // ENC-U07（需求第 37 条）：12 位与 10 位的数字串不替换——正则的前后界（(?<!\d)、(?!\d)）挡住长数字串与短串
    ILoggingEvent event =
        new LoggingEvent(
            "test", (Logger) LoggerFactory.getLogger("test"), Level.INFO, message, null, null);

    assertThat(converter.convert(event)).isEqualTo(expected);
  }

  static Stream<Arguments> maskingSamples() {
    return Stream.of(
        arguments("11 位本体", "13812345678", "138****5678"),
        arguments("E.164", "+8613812345678", "+86138****5678"),
        arguments("消息中间", "用户 13812345678 的绑定已更新", "用户 138****5678 的绑定已更新"),
        arguments("12 位不替换", "113812345678", "113812345678"),
        arguments("10 位不替换", "1381234567", "1381234567"));
  }
}
