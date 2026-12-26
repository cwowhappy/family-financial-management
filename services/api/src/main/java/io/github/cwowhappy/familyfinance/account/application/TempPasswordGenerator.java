package io.github.cwowhappy.familyfinance.account.application;

import java.security.SecureRandom;

/**
 * 临时密码的生成器（设计 5.2 节）：16 位，字符集是去掉 O、l、I 的字母和去掉 0、1 的数字， 用户抄写和辨认时不混淆。
 *
 * <p>字符集在 {@code config/AccountConfig} 之外、没有可调的参数，所以是普通类，由 {@code PasswordResetService} 直接构造。
 */
public final class TempPasswordGenerator {

  /** 生成用的字符集：大写字母去掉 O 和 I，小写字母去掉 l，数字去掉 0 和 1，共 57 个。 */
  static final String ALPHABET =
      "ABCDEFGHJKLMNPQRSTUVWXYZ" + "abcdefghijkmnopqrstuvwxyz" + "23456789";

  /** 临时密码的长度（设计 5.2 节）。 */
  private static final int LENGTH = 16;

  /** 按字符集生成一个 16 位的临时密码。 */
  public String generate(SecureRandom random) {
    StringBuilder password = new StringBuilder(LENGTH);
    for (int i = 0; i < LENGTH; i++) {
      password.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
    }
    return password.toString();
  }
}
