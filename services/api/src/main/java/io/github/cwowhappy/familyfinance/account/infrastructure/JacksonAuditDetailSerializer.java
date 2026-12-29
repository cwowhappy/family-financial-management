package io.github.cwowhappy.familyfinance.account.infrastructure;

import io.github.cwowhappy.familyfinance.account.application.AuditDetailSerializer;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * {@link AuditDetailSerializer} 的实现：用和 HTTP 响应同一个 {@code ObjectMapper}（{@code JsonConfig} 的约定一致——
 * 正文里只有字符串的清单，小数输出的定制不影响它，照 {@code JacksonRequestFingerprint} 的做法）。
 */
@Component
public class JacksonAuditDetailSerializer implements AuditDetailSerializer {

  private final ObjectMapper objectMapper;

  public JacksonAuditDetailSerializer(ObjectMapper objectMapper) {
    this.objectMapper = objectMapper;
  }

  @Override
  public String toJson(Object body) {
    return objectMapper.writeValueAsString(body);
  }
}
