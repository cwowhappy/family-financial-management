package io.github.cwowhappy.familyfinance.shared.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.swagger.v3.core.util.Json31;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.JsonSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 可空的对象引用在契约里要写成 anyOf 两支（Task 12a）：{@code $ref} 旁边的 {@code type: null} 是交集语义、
 * 生成前端类型的工具又不认，这里验证改写逻辑本身，不起 Spring 上下文。
 */
class NullableRefSchemasTest {

  /**
   * springdoc 交给定制器的样子（探针证实）：JsonSchema（SpecVersion V31）上 {@code $ref}、 {@code type="null"} 和
   * {@code types=[null]} 同时都在。
   */
  private static Schema<?> nullableRef(String ref) {
    return new JsonSchema().$ref(ref).type("null").types(new LinkedHashSet<>(Set.of("null")));
  }

  @Test
  @DisplayName("$ref 带 null 类型的 schema 换成 anyOf 两支：一支 $ref、一支 type 是 null")
  void rewritesNullableRefToAnyOf() throws Exception {
    OpenAPI openApi =
        openApiWithSchemas(
            "MembershipResponse",
            new JsonSchema()
                .addProperties(
                    "profile", nullableRef("#/components/schemas/MembershipProfileResponse")));

    NullableRefSchemas.rewrite(openApi);

    Schema<?> profile = propertyOf(openApi, "MembershipResponse", "profile");
    assertThat(profile.get$ref()).as("改写后本节点上不再有 $ref").isNull();
    assertThat(profile.getType()).as("改写后本节点上不再有 type").isNull();
    assertThat(profile.getTypes()).as("改写后本节点上不再有 types").isNull();
    @SuppressWarnings("unchecked")
    List<Schema<?>> branches = (List<Schema<?>>) (List<?>) profile.getAnyOf();
    assertThat(branches).as("anyOf 有两支").hasSize(2);
    assertThat(branches.get(0).get$ref())
        .isEqualTo("#/components/schemas/MembershipProfileResponse");
    assertThat(branches.get(0).getTypes()).as("$ref 一支不带类型").isNull();
    assertThat(branches.get(1).get$ref()).as("null 一支不带 $ref").isNull();
    assertThat(branches.get(1).getTypes()).containsExactly("null");
    // 生成前端类型的工具看到的就是这份 JSON（springdoc 用的就是 swagger-core 的 Json31 序列化）
    assertThat(Json31.mapper().writeValueAsString(profile))
        .isEqualTo(
            "{\"anyOf\":[{\"$ref\":\"#/components/schemas/MembershipProfileResponse\"},{\"type\":\"null\"}]}");
  }

  @Test
  @DisplayName("$ref 带 null 又带 description 时，anyOf 两支、description 保留在 anyOf 上")
  void keepsDescriptionOnRewrittenSchema() throws Exception {
    OpenAPI openApi =
        openApiWithSchemas(
            "MembershipResponse",
            new JsonSchema()
                .addProperties(
                    "profile",
                    nullableRef("#/components/schemas/MembershipProfileResponse")
                        .description("绑定的档案")));

    NullableRefSchemas.rewrite(openApi);

    Schema<?> profile = propertyOf(openApi, "MembershipResponse", "profile");
    assertThat(profile.getAnyOf()).hasSize(2);
    assertThat(profile.getDescription()).isEqualTo("绑定的档案");
    assertThat(profile.getAnyOf().get(0).getDescription()).as("分支上没有 description").isNull();
    assertThat(profile.getAnyOf().get(1).getDescription()).as("分支上没有 description").isNull();
  }

  @Test
  @DisplayName("$ref 不带 null 类型的 schema 原样不动")
  void keepsPlainRefUntouched() {
    Schema<?> plainRef = new JsonSchema().$ref("#/components/schemas/AccountTotals");
    OpenAPI openApi =
        openApiWithSchemas(
            "AccountListResponse", new JsonSchema().addProperties("totals", plainRef));

    NullableRefSchemas.rewrite(openApi);

    assertThat(propertyOf(openApi, "AccountListResponse", "totals")).isSameAs(plainRef);
  }

  @Test
  @DisplayName("$ref 旁边除了 null 还有别的类型的不动（只认类型恰为 null 的形态）")
  void keepsRefWithOtherTypesUntouched() {
    Schema<?> oddRef =
        new JsonSchema()
            .$ref("#/components/schemas/Odd")
            .types(new LinkedHashSet<>(List.of("string", "null")));
    OpenAPI openApi =
        openApiWithSchemas("OddHolder", new JsonSchema().addProperties("odd", oddRef));

    NullableRefSchemas.rewrite(openApi);

    assertThat(propertyOf(openApi, "OddHolder", "odd")).isSameAs(oddRef);
  }

  @Test
  @DisplayName("type 是 [\"string\", \"null\"] 的标量原样不动")
  void keepsNullableScalarUntouched() {
    Schema<?> birthDate =
        new JsonSchema().types(new LinkedHashSet<>(List.of("string", "null"))).format("date");
    OpenAPI openApi =
        openApiWithSchemas(
            "MemberProfileResponse", new JsonSchema().addProperties("birthDate", birthDate));

    NullableRefSchemas.rewrite(openApi);

    assertThat(propertyOf(openApi, "MemberProfileResponse", "birthDate")).isSameAs(birthDate);
  }

  @Test
  @DisplayName("嵌套都要走到：属性里的属性、items、additionalProperties、allOf/anyOf/oneOf 的成员")
  void rewritesNestedSchemas() {
    Schema<?> deep =
        new JsonSchema().addProperties("leaf", nullableRef("#/components/schemas/Deep"));
    Schema<?> list = new JsonSchema().items(nullableRef("#/components/schemas/Item"));
    Schema<?> map =
        new JsonSchema().additionalProperties(nullableRef("#/components/schemas/Value"));
    Schema<?> composed =
        new JsonSchema()
            .allOf(List.of(nullableRef("#/components/schemas/AllOfMember")))
            .anyOf(List.of(nullableRef("#/components/schemas/AnyOfMember")))
            .oneOf(List.of(nullableRef("#/components/schemas/OneOfMember")));
    OpenAPI openApi =
        openApiWithSchemas(
            "Nested",
            new JsonSchema()
                .addProperties("deep", deep)
                .addProperties("list", list)
                .addProperties("map", map)
                .addProperties("composed", composed));

    NullableRefSchemas.rewrite(openApi);

    assertAnyOfRef(
        propertyOf(openApi, "Nested", "deep").getProperties().get("leaf"),
        "#/components/schemas/Deep",
        "属性里的属性");
    assertAnyOfRef(
        propertyOf(openApi, "Nested", "list").getItems(), "#/components/schemas/Item", "items");
    assertAnyOfRef(
        (Schema<?>) propertyOf(openApi, "Nested", "map").getAdditionalProperties(),
        "#/components/schemas/Value",
        "additionalProperties");
    Schema<?> rewritten = propertyOf(openApi, "Nested", "composed");
    assertAnyOfRef(rewritten.getAllOf().get(0), "#/components/schemas/AllOfMember", "allOf 的成员");
    assertAnyOfRef(rewritten.getAnyOf().get(0), "#/components/schemas/AnyOfMember", "anyOf 的成员");
    assertAnyOfRef(rewritten.getOneOf().get(0), "#/components/schemas/OneOfMember", "oneOf 的成员");
  }

  @Test
  @DisplayName("路径里内联的 schema 也要走到：参数、请求体、响应、响应头")
  void rewritesInlineSchemasInPaths() {
    Parameter parameter =
        new Parameter()
            .name("filter")
            .in("query")
            .schema(nullableRef("#/components/schemas/Param"));
    RequestBody requestBody =
        new RequestBody()
            .content(
                new Content()
                    .addMediaType(
                        "application/json",
                        new MediaType().schema(nullableRef("#/components/schemas/Body"))));
    Header header = new Header().schema(nullableRef("#/components/schemas/HeaderValue"));
    ApiResponse response =
        new ApiResponse()
            .headers(Map.of("X-Next", header))
            .content(
                new Content()
                    .addMediaType(
                        "application/json",
                        new MediaType().schema(nullableRef("#/components/schemas/Reply"))));
    OpenAPI openApi =
        new OpenAPI()
            .paths(
                new Paths()
                    .addPathItem(
                        "/things",
                        new PathItem()
                            .get(
                                new Operation()
                                    .parameters(List.of(parameter))
                                    .requestBody(requestBody)
                                    .responses(
                                        new ApiResponses().addApiResponse("200", response)))));

    NullableRefSchemas.rewrite(openApi);

    assertAnyOfRef(parameter.getSchema(), "#/components/schemas/Param", "参数的 schema");
    assertAnyOfRef(
        requestBody.getContent().get("application/json").getSchema(),
        "#/components/schemas/Body",
        "请求体的 schema");
    assertAnyOfRef(
        response.getContent().get("application/json").getSchema(),
        "#/components/schemas/Reply",
        "响应的 schema");
    assertAnyOfRef(header.getSchema(), "#/components/schemas/HeaderValue", "响应头的 schema");
  }

  /** 断言一个改写后的节点是 anyOf 两支：一支只有 {@code $ref} 指向目标，一支类型只有 null。 */
  private static void assertAnyOfRef(Schema<?> schema, String refTarget, String where) {
    assertThat(schema.get$ref()).as("%s：本节点上不再有 $ref", where).isNull();
    assertThat(schema.getAnyOf()).as("%s：anyOf 有两支", where).hasSize(2);
    assertThat(schema.getAnyOf().get(0).get$ref()).as("%s：$ref 一支", where).isEqualTo(refTarget);
    assertThat(schema.getAnyOf().get(0).getTypes()).as("%s：$ref 一支不带类型", where).isNull();
    assertThat(schema.getAnyOf().get(1).get$ref()).as("%s：null 一支不带 $ref", where).isNull();
    assertThat(schema.getAnyOf().get(1).getTypes())
        .as("%s：null 一支的类型", where)
        .containsExactly("null");
  }

  /** 组一份只有 components.schemas 的文档。 */
  private static OpenAPI openApiWithSchemas(String schemaName, Schema<?> schema) {
    Components components = new Components();
    components.addSchemas(schemaName, schema);
    return new OpenAPI().components(components);
  }

  private static Schema<?> propertyOf(OpenAPI openApi, String schemaName, String propertyName) {
    return ((Schema<?>) openApi.getComponents().getSchemas().get(schemaName))
        .getProperties()
        .get(propertyName);
  }
}
