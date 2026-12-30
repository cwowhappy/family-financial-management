package io.github.cwowhappy.familyfinance.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cwowhappy.familyfinance.shared.application.ClientInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

/**
 * 记录客户端信息前的地址规范化：{@code ClientRequests.of} 经 {@link IpAddresses} 把 IPv6 压成 RFC 5952 的记法（F-004 遗留
 * 16）。
 */
class ClientRequestsTest {

  @Test
  @DisplayName("读客户端信息时把展开的 IPv6 来源地址规范化成压缩记法（F-004 遗留 16）")
  void normalizesRemoteAddressBeforeRecording() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    // MockHttpServletRequest 只带显式设置的值：这里设展开形态的环回地址（getRemoteAddr 对 IPv6 不压缩零）
    request.setRemoteAddr("0:0:0:0:0:0:0:1");

    ClientInfo client = ClientRequests.of(request);

    assertThat(client.ipAddress()).isEqualTo("::1");
  }
}
