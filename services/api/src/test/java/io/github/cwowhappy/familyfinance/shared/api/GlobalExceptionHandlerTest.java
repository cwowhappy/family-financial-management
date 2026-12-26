package io.github.cwowhappy.familyfinance.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.MessageSourceResolvable;

/**
 * 异常处理器里约束名到校验码的映射（ACC-I04 的前提，接口设计 5.1 节）：约束名一般是大写加下划线， 格式的 {@code Pattern} 输出 {@code
 * INVALID_FORMAT}。
 */
class GlobalExceptionHandlerTest {

  @Test
  @DisplayName("格式的校验失败输出 INVALID_FORMAT（ACC-I04 的前提）")
  void mapsPatternToInvalidFormat() {
    // 接口设计 5.1 节第 2 条：参数的格式不对是 INVALID_FORMAT，不输出约束自己的名字
    assertThat(GlobalExceptionHandler.constraintCode("Pattern")).isEqualTo("INVALID_FORMAT");
    // 其余的约束名照旧转成大写加下划线
    assertThat(GlobalExceptionHandler.constraintCode("NotBlank")).isEqualTo("NOT_BLANK");
    assertThat(GlobalExceptionHandler.constraintCode("Size")).isEqualTo("SIZE");
    // Spring 给每个错误一组代码，从具体到一般，取最后一个（约束的名字）
    assertThat(
            GlobalExceptionHandler.constraintOf(
                resolvableWith("Pattern.register.username", "Pattern")))
        .isEqualTo("INVALID_FORMAT");
    // 拿不到约束的名字时不捏造一个码
    assertThat(GlobalExceptionHandler.constraintOf(resolvableWith())).isEqualTo("INVALID");
  }

  /** 码组固定的可解析错误，模拟 Spring 校验错误给出的代码列表。 */
  private static MessageSourceResolvable resolvableWith(String... codes) {
    return new MessageSourceResolvable() {
      @Override
      public String getDefaultMessage() {
        return "说明";
      }

      @Override
      public String[] getCodes() {
        return codes.length == 0 ? null : codes;
      }
    };
  }
}
