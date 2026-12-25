package io.github.cwowhappy.familyfinance.shared.api;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** 健康检查，公开的接口。反向代理把它转给接口服务，用来验证整套环境是通的。容器内部的健康检查用 {@code /actuator/health}。 */
@RestController
public class HealthController {

  public static final String PATH = "/api/v1/health";

  private final BuildProperties buildProperties;

  public HealthController(ObjectProvider<BuildProperties> buildProperties) {
    this.buildProperties = buildProperties.getIfAvailable();
  }

  @GetMapping(PATH)
  public HealthResponse health() {
    return new HealthResponse(
        "ok", "api", buildProperties == null ? "unknown" : buildProperties.getVersion());
  }
}
