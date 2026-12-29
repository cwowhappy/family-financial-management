package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.shared.application.FieldEncryptionProperties;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import io.github.cwowhappy.familyfinance.shared.infrastructure.AesGcmFieldCipher;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 字段加密的装配（设计 1.3、5.2 节）：AES-256-GCM 的实现是有状态的（密钥在内存里），做成单个 bean； 主密钥的校验在 {@link
 * FieldEncryptionProperties} 的构造里，缺了或配错了启动就炸出来。
 *
 * <p>手机号的属性转换器由 Hibernate 经 {@code SpringBeanContainer} 创建，构造注入的就是这个 bean（设计 1.3 节的 BeanContainer
 * 那条路）。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FieldEncryptionProperties.class)
public class FieldEncryptionConfig {

  @Bean
  FieldCipher fieldCipher(FieldEncryptionProperties properties) {
    return new AesGcmFieldCipher(properties);
  }
}
