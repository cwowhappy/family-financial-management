package io.github.cwowhappy.familyfinance.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI 文档的基本信息。文档只在 local 和 test 配置下开启（T-09）。 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

  @Bean
  OpenAPI familyFinanceOpenApi(ObjectProvider<BuildProperties> buildProperties) {
    BuildProperties properties = buildProperties.getIfAvailable();
    String version = properties == null ? "unknown" : properties.getVersion();
    return new OpenAPI().info(new Info().title("家庭财务管理系统的接口").version(version));
  }
}
