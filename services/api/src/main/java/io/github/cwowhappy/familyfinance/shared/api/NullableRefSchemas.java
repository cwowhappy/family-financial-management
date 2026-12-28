package io.github.cwowhappy.familyfinance.shared.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 把契约里可空的对象引用写成 anyOf 两支（Task 12a）：springdoc 对标了 {@code nullable = true} 的对象引用， 生成的是 {@code $ref}
 * 旁边挂一个 {@code type: null}（swagger-core 的 #5077、#5115、#5160， springdoc 的 #3138、#3275）。这是
 * swagger-core 在 OpenAPI 3.1 下的已知问题。
 *
 * <p>这个写法两头都不对：按 JSON Schema 2020-12 的语义，{@code $ref} 和兄弟键是交集（既要是引用的类型、又要是 null， 什么都不满足）； 生成前端类型的
 * {@code @hey-api/openapi-ts} 又忽略 {@code $ref} 的兄弟键，把可空当成不可空。OAS 3.1 下生成器都认的写法是 {@code anyOf:
 * [{"$ref": …}, {"type": "null"}]}，这里把文档里所有这样的 schema 统一改写成它。接口返回的 JSON 不变（值还是 null）。
 *
 * <p>只改文档生成的最后一步（{@code OpenApiConfig} 里的 {@code OpenApiCustomizer} 调进来）， DTO 的类型和响应的数据都不动。
 */
public final class NullableRefSchemas {

  private NullableRefSchemas() {}

  /** 在整份文档里改写：components 的全部 schema、路径里内联的参数和请求/响应的 schema。 */
  public static void rewrite(OpenAPI openApi) {
    if (openApi.getComponents() != null && openApi.getComponents().getSchemas() != null) {
      openApi.getComponents().getSchemas().replaceAll((name, schema) -> rewritten(schema));
    }
    if (openApi.getPaths() != null) {
      openApi.getPaths().values().forEach(NullableRefSchemas::rewriteIn);
    }
  }

  /**
   * 深入一个 schema 节点：先改写子节点（属性、items、additionalProperties、allOf/anyOf/oneOf 的成员）， 再看本节点要不要换。
   * 返回本节点改写后的样子（原样或 anyOf 两支）。子集合一律换成新集合，不去动可能不可变的原集合。
   */
  private static Schema<?> rewritten(Schema<?> schema) {
    if (schema == null) {
      return null;
    }
    Map<String, Schema> properties = schema.getProperties();
    if (properties != null) {
      Map<String, Schema> rewrittenProperties = new LinkedHashMap<>();
      properties.forEach((name, child) -> rewrittenProperties.put(name, rewritten(child)));
      schema.setProperties(rewrittenProperties);
    }
    if (schema.getItems() != null) {
      schema.setItems(rewritten(schema.getItems()));
    }
    if (schema.getAdditionalProperties() instanceof Schema<?> additional) {
      schema.setAdditionalProperties(rewritten(additional));
    }
    schema.setAllOf(rewrittenEach(schema.getAllOf()));
    schema.setAnyOf(rewrittenEach(schema.getAnyOf()));
    schema.setOneOf(rewrittenEach(schema.getOneOf()));
    if (isNullableRef(schema)) {
      return asAnyOfWithNull(schema);
    }
    return schema;
  }

  private static List<Schema> rewrittenEach(List<Schema> schemas) {
    if (schemas == null) {
      return null;
    }
    List<Schema> rewrittenList = new ArrayList<>(schemas.size());
    for (Schema child : schemas) {
      rewrittenList.add(rewritten(child));
    }
    return rewrittenList;
  }

  /**
   * 是不是「{@code $ref} 旁边只声明了 null 类型」：springdoc 交来的 {@code type="null"} 和 {@code types=[null]} 都算。
   * 只认这一种形态（springdoc 实际产出的就是它）：引用旁边还挂着别的类型的（{@code types=[string, null]} 之类）不动，那种形态现在不会出现，真出现了由
   * {@code OpenApiContractTest} 的整树遍历报出来再定怎么写。
   */
  private static boolean isNullableRef(Schema<?> schema) {
    if (schema.get$ref() == null) {
      return false;
    }
    if (schema.getTypes() != null) {
      return schema.getTypes().equals(Set.of("null"));
    }
    return "null".equals(schema.getType());
  }

  /** 换成 anyOf 两支：一支 $ref、一支 type 是 null；{@code description} 这类兄弟说明留在 anyOf 上。 */
  private static Schema<?> asAnyOfWithNull(Schema<?> schema) {
    JsonSchema anyOf = new JsonSchema();
    anyOf.setAnyOf(
        List.of(new JsonSchema().$ref(schema.get$ref()), new JsonSchema().types(Set.of("null"))));
    if (schema.getDescription() != null) {
      anyOf.setDescription(schema.getDescription());
    }
    return anyOf;
  }

  private static void rewriteIn(PathItem pathItem) {
    if (pathItem == null) {
      return;
    }
    rewriteParameters(pathItem.getParameters());
    pathItem
        .readOperations()
        .forEach(operation -> {
          rewriteParameters(operation.getParameters());
          rewriteContent(operation.getRequestBody());
          if (operation.getResponses() != null) {
            operation.getResponses().values().forEach(NullableRefSchemas::rewriteIn);
          }
        });
  }

  private static void rewriteIn(ApiResponse response) {
    if (response == null) {
      return;
    }
    rewriteMediaTypes(response.getContent());
    Map<String, Header> headers = response.getHeaders();
    if (headers != null) {
      headers.values().forEach(header -> header.setSchema(rewritten(header.getSchema())));
    }
  }

  private static void rewriteContent(RequestBody requestBody) {
    if (requestBody == null) {
      return;
    }
    rewriteMediaTypes(requestBody.getContent());
  }

  private static void rewriteParameters(List<Parameter> parameters) {
    if (parameters == null) {
      return;
    }
    parameters.forEach(parameter -> parameter.setSchema(rewritten(parameter.getSchema())));
  }

  private static void rewriteMediaTypes(Map<String, MediaType> mediaTypes) {
    if (mediaTypes == null) {
      return;
    }
    mediaTypes.values().forEach(mediaType -> mediaType.setSchema(rewritten(mediaType.getSchema())));
  }
}
