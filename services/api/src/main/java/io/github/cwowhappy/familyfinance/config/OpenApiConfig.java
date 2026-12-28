package io.github.cwowhappy.familyfinance.config;

import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.github.cwowhappy.familyfinance.shared.api.NullableRefSchemas;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.servers.Server;
import java.math.BigDecimal;
import java.util.List;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** OpenAPI 文档的基本信息。文档只在 local 和 test 配置下开启（T-09）。 */
@Configuration(proxyBeanMethods = false)
public class OpenApiConfig {

  static {
    // 小数在 JSON 里是十进制的字符串（接口设计 2.2 第 6 条）：springdoc 默认把 BigDecimal 生成 number，
    // 按官方的办法换成 string，文档里的类型才是 string（设计 5.4 节）
    SpringDocUtils.getConfig().replaceWithSchema(BigDecimal.class, new StringSchema());
    // 当前用户由参数解析器从会话里取（设计 2.4 节），不通过查询串传入：按参数类型统一忽略，
    // 这里配一处，springdoc 不再把它扫成文档里的查询参数，以后新加的控制器不用记得标注
    SpringDocUtils.getConfig().addRequestWrapperToIgnore(CurrentUser.class);
  }

  @Bean
  OpenAPI familyFinanceOpenApi(ObjectProvider<BuildProperties> buildProperties) {
    BuildProperties properties = buildProperties.getIfAvailable();
    String version = properties == null ? "unknown" : properties.getVersion();
    Server sameOrigin = new Server().url("/").description("接口和页面同源，基地址 /api/v1");
    return new OpenAPI()
        .info(new Info().title("家庭财务管理系统的接口").version(version))
        // 显式给出 servers：不设的话 springdoc 会写入“本次请求的主机和端口”，契约文件的输出就不稳定（决策 09）
        .servers(List.of(sameOrigin));
  }

  @Bean
  OpenApiCustomizer nullableObjectRefCustomizer() {
    // 可空的对象引用 springdoc 生成的是 $ref 旁边挂 type: null（3.1 下那是交集语义，生成前端类型的工具也不认），
    // 交给 NullableRefSchemas 统一改写成 anyOf 两支（Task 12a）
    return NullableRefSchemas::rewrite;
  }
}
