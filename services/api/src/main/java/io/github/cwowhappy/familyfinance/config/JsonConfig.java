package io.github.cwowhappy.familyfinance.config;

import java.math.BigDecimal;
import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

/**
 * JSON 的约定。
 *
 * <p>小数（{@link BigDecimal}）在 JSON 里一律输出成十进制的字符串，例如 {@code "1234.56"}，不用 JSON 的数字。 依据是接口设计 2.2
 * 节：金额和汇率是十进制的字符串，浮点数表示不了精确的十进制数。这样接口的 DTO 里不用逐个字段加注解。 输入两种形式都接受，解析成 {@link BigDecimal} 时不会有精度的损失。
 */
@Configuration(proxyBeanMethods = false)
public class JsonConfig {

  /** 模块的名字，出现在 {@code ObjectMapper} 已注册的模块里。 */
  static final String MODULE_NAME = "decimal-as-text";

  @Bean
  JsonMapperBuilderCustomizer decimalAsText() {
    return builder ->
        builder.addModule(
            new SimpleModule(MODULE_NAME)
                .addSerializer(BigDecimal.class, ToStringSerializer.instance));
  }
}
