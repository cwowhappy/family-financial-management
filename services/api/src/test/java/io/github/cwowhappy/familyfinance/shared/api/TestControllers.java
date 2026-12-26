package io.github.cwowhappy.familyfinance.shared.api;

import io.github.cwowhappy.familyfinance.sample.domain.exception.SampleItemAlreadyArchivedException;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 只在测试里用的接口，用来验证参数校验和错误的响应（接口设计第 5 章）。不是业务代码。
 *
 * <p>{@link TestEndpointsSecurity} 让这些接口不要求登录。{@code @Hidden} 让 springdoc 不把它们扫进 OpenAPI
 * 的文档：导出的契约文件是对外的接口清单，生产环境里没有这些接口。
 */
@Hidden
@RestController
@RequestMapping("/api/v1/test")
class TestControllers {

  /** 请求体：两个字段各带一条校验的规则。 */
  record EchoRequest(
      @NotBlank(message = "名称不能为空") String name,
      @Positive(message = "金额必须大于 0") BigDecimal amount) {}

  @PostMapping("/echo")
  EchoRequest echo(@Valid @RequestBody EchoRequest request) {
    return request;
  }

  /** 查询参数上带校验的规则。 */
  @GetMapping("/required")
  String required(@RequestParam @Min(value = 1, message = "页码从 1 开始") int page) {
    return "page " + page;
  }

  /** 抛出一个业务规则的错误码，预期是 422。 */
  @GetMapping("/business-rule")
  void businessRule() {
    throw new SampleItemAlreadyArchivedException(new UUID(0L, 1L));
  }

  /** 抛出一个预料之外的异常，预期是 500，并且不外泄内部的细节。 */
  @GetMapping("/boom")
  void boom() {
    throw new IllegalStateException("测试用的、预料之外的异常");
  }

  /** 只接受 JSON，用来验证不支持的内容类型。 */
  @PostMapping(value = "/json-only", consumes = MediaType.APPLICATION_JSON_VALUE)
  String jsonOnly() {
    return "ok";
  }
}
