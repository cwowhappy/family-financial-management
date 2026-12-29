package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * 手机号的属性转换器：写库加密、读库解密（需求第 40 条；设计 1.3 节）。业务代码只见 {@link PhoneNumber} 值对象，加解密只发生在这里。
 *
 * <p>{@link FieldCipher} 的来源是 Spring Boot 自动注册的 {@code SpringBeanContainer}：Hibernate 实例化转换器时走
 * Spring 的构造注入（两个构造器里 Spring 会选中带参数的那个）；没有容器时（Hibernate 自己实例化）走无参构造器，从 {@link
 * PhoneColumnConverters} 的静态持有者取——装配（{@code FieldEncryptionConfig}）在创建 bean 时已 configure 过一次， 取不到抛
 * {@link IllegalStateException}（说明装配漏了）。
 *
 * <p>两个工厂各管一种形式：写库加密的是 {@link PhoneNumber#value()} 的 E.164 规范形式，读库用 {@link PhoneNumber#ofE164}
 * 构造，互相不放宽。
 */
@Converter
public class PhoneNumberCipherConverter implements AttributeConverter<PhoneNumber, String> {

  private final FieldCipher cipher;

  public PhoneNumberCipherConverter() {
    this(PhoneColumnConverters.requiredCipher());
  }

  public PhoneNumberCipherConverter(FieldCipher cipher) {
    this.cipher = cipher;
  }

  @Override
  public String convertToDatabaseColumn(PhoneNumber attribute) {
    return attribute == null ? null : cipher.encrypt(attribute.value());
  }

  @Override
  public PhoneNumber convertToEntityAttribute(String dbData) {
    return dbData == null ? null : PhoneNumber.ofE164(cipher.decrypt(dbData));
  }
}
