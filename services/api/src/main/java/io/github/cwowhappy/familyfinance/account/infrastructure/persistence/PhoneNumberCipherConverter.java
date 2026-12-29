package io.github.cwowhappy.familyfinance.account.infrastructure.persistence;

import io.github.cwowhappy.familyfinance.account.domain.PhoneNumber;
import io.github.cwowhappy.familyfinance.shared.domain.FieldCipher;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * 手机号的属性转换器：写库加密、读库解密（需求第 40 条；设计 1.3 节）。业务代码只见 {@link PhoneNumber} 值对象，加解密只发生在这里。
 *
 * <p>转换器由 Hibernate 经 {@code BeanContainer}（Spring Boot 4.1.4 自动注册成 {@code
 * SpringBeanContainer}）实例化： 类里声明的构造器恰好这一个带参的，Spring 创建它时自动注入上下文里的 {@link FieldCipher} bean，没有静态状态。
 *
 * <p>两个工厂各管一种形式：写库加密的是 {@link PhoneNumber#value()} 的 E.164 规范形式，读库用 {@link PhoneNumber#ofE164}
 * 构造，互相不放宽。
 */
@Converter
public class PhoneNumberCipherConverter implements AttributeConverter<PhoneNumber, String> {

  private final FieldCipher cipher;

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
