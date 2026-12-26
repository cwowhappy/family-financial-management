package io.github.cwowhappy.familyfinance.support;

import java.util.UUID;

/** 测试数据的命名：用例之间互不依赖，每条用例自己造数据，名字加一段随机后缀保证互不相等。 */
public final class TestNames {

  private TestNames() {}

  /** 一段随机的十六进制（8 个字符），拼在用户名后面保证互不相等。 */
  public static String randomSuffix() {
    return UUID.randomUUID().toString().substring(0, 8);
  }
}
