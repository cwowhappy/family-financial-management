package io.github.cwowhappy.familyfinance.shared.api;

import java.net.InetAddress;
import java.net.UnknownHostException;

/**
 * 来源地址的规范化（F-004 遗留 16；设计第 6 章第二张表）：IPv6 字面量按 RFC 5952 压缩成 {@code ::} 的记法， 别的输入原样返回。
 *
 * <p>{@code InetAddress.getHostAddress()} 对 IPv6 不压缩零（{@code 0:0:0:0:0:0:0:1} 原样返回），
 * 而来源地址进审计日志、端到端按压缩后的形态断言 （E2E-10 的正则），记录前在这里统一压缩：最长的连续零段压成 {@code ::}（一样长压左边的一段），
 * 每段去前导零、用小写。只处理字面量：输入不含冒号 （IPv4、主机名）不进 {@code InetAddress.getByName}，不做 DNS 解析。
 */
public final class IpAddresses {

  private IpAddresses() {}

  /**
   * IPv6 字面量压缩成 RFC 5952 的记法；{@code null}、不含冒号的输入和解析不出的输入原样返回。 IPv4 映射的写法（{@code
   * ::ffff:127.0.0.1}）Java 解析成四字节的 IPv4 地址，这里保持原样的点分写法。
   */
  public static String normalize(String address) {
    if (address == null || address.indexOf(':') < 0) {
      return address;
    }
    byte[] bytes;
    try {
      // 输入含冒号（IPv6 字面量的形状）才会走到这里；getByName 对其它的输入会查 DNS，不能放它进去
      bytes = InetAddress.getByName(address).getAddress();
    } catch (UnknownHostException e) {
      return address; // 形状像字面量但不是合法字面量的原样返回，不改变记录的内容
    }
    if (bytes.length != 16) {
      return address;
    }
    return compressed(bytes);
  }

  /** 八组按 RFC 5952 输出：每段小写、去前导零，最长的连续零段（至少两段）压成 {@code ::}，一样长压左边。 */
  private static String compressed(byte[] bytes) {
    int[] groups = new int[8];
    for (int i = 0; i < 8; i++) {
      groups[i] = ((bytes[i * 2] & 0xFF) << 8) | (bytes[i * 2 + 1] & 0xFF);
    }
    // 最长的零段，一样长取最先出现的：后来的等长段不替换（严格大于才换）
    int bestStart = -1;
    int bestLength = 1;
    int currentStart = -1;
    int currentLength = 0;
    for (int i = 0; i < 8; i++) {
      if (groups[i] != 0) {
        currentLength = 0;
        continue;
      }
      if (currentLength == 0) {
        currentStart = i;
      }
      currentLength++;
      if (currentLength > bestLength) {
        bestStart = currentStart;
        bestLength = currentLength;
      }
    }
    if (bestStart < 0) {
      return joined(groups, 0, 8); // 没有可压的零段（连续零不足两段）
    }
    String before = joined(groups, 0, bestStart);
    String after = joined(groups, bestStart + bestLength, 8);
    if (before.isEmpty() && after.isEmpty()) {
      return "::";
    }
    if (before.isEmpty()) {
      return "::" + after;
    }
    if (after.isEmpty()) {
      return before + "::";
    }
    return before + "::" + after;
  }

  /** [from, to) 之间的组拼成冒号分隔的十六进制（小写、无前导零）。 */
  private static String joined(int[] groups, int from, int to) {
    StringBuilder text = new StringBuilder();
    for (int i = from; i < to; i++) {
      if (text.length() > 0) {
        text.append(':');
      }
      text.append(Integer.toHexString(groups[i]));
    }
    return text.toString();
  }
}
