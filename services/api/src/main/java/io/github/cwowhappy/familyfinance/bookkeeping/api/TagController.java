package io.github.cwowhappy.familyfinance.bookkeeping.api;

import io.github.cwowhappy.familyfinance.bookkeeping.application.TagService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CreateTagRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TagResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.UpdateTagRequest;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * 标签的接口（FS-SET-02，设计 2.2 节）：列表和新增、改名、删除三个写接口。 账本的标识只从路径里取（接口设计 2.1 节第 3 条），当前的用户由参数解析器按类型接进来（设计 2.4
 * 节）。
 *
 * <p>权限的校验在应用服务里判（GR-02、GR-03；设计 2.5 节）：读的用 {@code READ}，写的用 {@code MANAGE_CATEGORY}， 账本不存在或不是自己的都是
 * 403（FORBIDDEN），响应里没有任何数据；标签不在路径里的账本是 404。 写接口不要求 {@code
 * Idempotency-Key}：它们不改资金，重复提交的结果是幂等的或者是重名、不存在的错误（设计 2.5 节）。
 */
@RestController
public class TagController {

  /** 账本下的标签集合（设计 2.2 节）。 */
  public static final String PATH_TAGS = "/api/v1/ledgers/{ledgerId}/tags";

  /** 单个标签。 */
  public static final String PATH_TAG = PATH_TAGS + "/{tagId}";

  private final TagService tagService;

  public TagController(TagService tagService) {
    this.tagService = tagService;
  }

  /**
   * 标签列表（TAG-I04）：一个账本的全部标签，按名称排（顺序在应用服务里由仓储定），管理页的标签一栏用。
   *
   * <p>operationId 显式声明：不占“list”这个名字，别的列表接口生成的 {@code operationId} 不会被顺延改名（API-C01）。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @param ledgerId 账本的标识，从路径里取
   * @return 标签列表
   */
  @Operation(operationId = "listTags")
  @GetMapping(PATH_TAGS)
  public TagListResponse list(CurrentUser current, @PathVariable UUID ledgerId) {
    return tagService.list(current.userId(), ledgerId);
  }

  /**
   * 新建标签（FS-SET-02 处理逻辑第 8 步，TAG-I04 到 I07、I12、I13）：重名、上限 50 个由应用服务核对。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param request 请求
   * @return 201，建好的标签
   */
  // springdoc 从 ResponseEntity.status(CREATED) 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "201", description = "建好的标签")
  @Operation(operationId = "createTag")
  @PostMapping(value = PATH_TAGS, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<TagResponse> create(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @Valid @RequestBody CreateTagRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(tagService.create(current.userId(), ledgerId, request));
  }

  /**
   * 标签改名（FS-SET-02 处理逻辑第 8 步，TAG-I08 到 I10）：重名排除自己（改成自己现在的名称不算重名）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param tagId 标签的标识，从路径里取
   * @param request 请求
   * @return 改名后的标签
   */
  @Operation(operationId = "updateTag")
  @PutMapping(value = PATH_TAG, consumes = MediaType.APPLICATION_JSON_VALUE)
  public TagResponse rename(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @PathVariable UUID tagId,
      @Valid @RequestBody UpdateTagRequest request) {
    return tagService.rename(current.userId(), ledgerId, tagId, request);
  }

  /**
   * 删除标签（FS-SET-02 处理逻辑第 8 步，TAG-I11、I13、I14）：物理删除，流水不受影响；204，没有正文。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param tagId 标签的标识，从路径里取
   * @return 204
   */
  // springdoc 从 ResponseEntity.noContent() 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "204", description = "标签已删除，没有返回的内容")
  @Operation(operationId = "deleteTag")
  @DeleteMapping(PATH_TAG)
  public ResponseEntity<Void> delete(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID tagId) {
    tagService.delete(current.userId(), ledgerId, tagId);
    return ResponseEntity.noContent().build();
  }
}
