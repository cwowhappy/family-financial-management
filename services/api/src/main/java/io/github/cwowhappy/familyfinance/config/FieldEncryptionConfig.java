package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.account.infrastructure.persistence.PhoneColumnConverters;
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
 * <p>创建 bean 的同时把它交给 {@link PhoneColumnConverters} 的静态持有者一次——属性转换器由 Hibernate 实例化， Spring 的 {@code
 * SpringBeanContainer} 走得通时构造注入，走不通时从持有者取（设计 1.3 节的两条路都备好）。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(FieldEncryptionProperties.class)
public class FieldEncryptionConfig {

  @Bean
  FieldCipher fieldCipher(FieldEncryptionProperties properties) {
    AesGcmFieldCipher cipher = new AesGcmFieldCipher(properties);
    PhoneColumnConverters.configure(cipher);
    return cipher;
  }
}
