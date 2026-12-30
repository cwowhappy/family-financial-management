package io.github.cwowhappy.familyfinance.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 来源地址的 IPv6 规范化（F-004 遗留 16；设计 5.7 节之外的第二张表）：字面量按 RFC 5952 压缩成 {@code ::} 的记法， 其余输入原样返回。 {@code
 * InetAddress.getHostAddress()} 对 IPv6 不压缩零（{@code 0:0:0:0:0:0:0:1} 原样返回），要自己压—— 压缩后的三种形态才是端到端断言认的
 * （{@code apps/web/e2e/auth.spec.ts} 的正则，E2E-10）。
 */
class IpAddressesTest {

  @ParameterizedTest(name = "{0} -> {1}")
  @CsvSource({
    // 展开的环回地址压成压缩记法
    "0:0:0:0:0:0:0:1, ::1",
    // 已经压缩的不变
    "::1, ::1",
    // IPv4 映射的写法保持点分的尾巴
    "::ffff:127.0.0.1, ::ffff:127.0.0.1",
    // IPv4 原样
    "127.0.0.1, 127.0.0.1",
    // 主机名原样（不做 DNS 解析）
    "example.com, example.com",
    // 一样长的零段压左边的一段（RFC 5952 第 2.2 节第 2 条）
    "2001:db8:0:0:1:0:0:1, 2001:db8::1:0:0:1",
  })
  @DisplayName("IPv6 字面量按 RFC 5952 压缩，IPv4 和别的输入原样返回（F-004 遗留 16）")
  void normalizesIpv6LiteralsAndKeepsOthersAsIs(String input, String expected) {
    assertThat(IpAddresses.normalize(input)).isEqualTo(expected);
  }
}
