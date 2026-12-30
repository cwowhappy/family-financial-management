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
    // 主机名原样。这条的期望在“做了 DNS”的实现下也一样，行为上钉不住不做 DNS——守卫在 normalize 的第一行（输入不含冒号不进 getByName）
    "example.com, example.com",
    // 一样长的零段压左边的一段（RFC 5952 第 2.2 节第 2 条）
    "2001:db8:0:0:1:0:0:1, 2001:db8::1:0:0:1",
    // ── 修复轮补的解析边界 ──
    // 形状像字面量但解析不出的原样返回，不抛异常
    "::::, ::::",
    "zz::gg, zz::gg",
    // 没有可压的连续零段（不足两段）：原样
    "2001:db8:1:2:3:4:5:6, 2001:db8:1:2:3:4:5:6",
    // 单个零组不压（压它没有意义，RFC 5952 只压至少两段的零段）
    "2001:db8:1:0:1:1:1:1, 2001:db8:1:0:1:1:1:1",
    // 全零压成 ::
    "0:0:0:0:0:0:0:0, ::",
    // 零段在尾部：压缩后收尾是 ::
    "2001:db8:1:0:0:0:0:0, 2001:db8:1::",
  })
  @DisplayName("IPv6 字面量按 RFC 5952 压缩，IPv4 和别的输入原样返回（F-004 遗留 16）")
  void normalizesIpv6LiteralsAndKeepsOthersAsIs(String input, String expected) {
    assertThat(IpAddresses.normalize(input)).isEqualTo(expected);
  }
}
