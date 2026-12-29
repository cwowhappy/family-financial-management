package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import java.util.Objects;

/**
 * 属性转换器拿 {@link FieldCipher} 的静态持有者：转换器由 Hibernate 实例化，当 Spring 的 {@code SpringBeanContainer}
 * 走不通（Hibernate 自己实例化、走无参构造器）时从这里取。
 *
 * <p>装配处（{@code FieldEncryptionConfig}）在创建加密 bean 时 {@link #configure} 一次；取不到抛 {@link
 * IllegalStateException}——说明装配漏了，启动后的第一次读写就炸出来（设计 1.3 节）。
 */
public final class PhoneColumnConverters {

  private static volatile FieldCipher cipher;

  private PhoneColumnConverters() {}

  /** 装配处创建 bean 时调用一次（幂等：后到的覆盖先到的）。 */
  public static void configure(FieldCipher fieldCipher) {
    cipher = Objects.requireNonNull(fieldCipher, "FieldCipher 不能为空");
  }

  /** 转换器取加密实现：没配置过抛 {@link IllegalStateException}（装配漏了）。 */
  static FieldCipher requiredCipher() {
    FieldCipher configured = cipher;
    if (configured == null) {
      throw new IllegalStateException(
          "PhoneColumnConverters 没有配置 FieldCipher：字段加密的装配（FieldEncryptionConfig）漏了");
    }
    return configured;
  }
}
