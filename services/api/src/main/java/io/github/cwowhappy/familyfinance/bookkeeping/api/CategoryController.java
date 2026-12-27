package io.github.cwowhappy.familyfinance.bookkeeping.api;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategoryService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CreateCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.MergeCategoryRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.UpdateCategoryRequest;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分类的接口（FS-TXN-02、FS-SET-02，设计 2.1 节）：列表（默认只有状态正常的，可带已隐藏的）和 新增、编辑、隐藏、取消隐藏、合并、删除六个写接口。 账本的标识只从路径里取
 * （接口设计 2.1 节第 3 条），当前的用户由参数解析器按类型接进来（设计 2.4 节）。
 *
 * <p>权限的校验在应用服务里判（GR-02、GR-03；设计 2.5 节）：读的用 {@code READ}，写的用 {@code MANAGE_CATEGORY}， 账本不存在或不是自己的都是
 * 403 （FORBIDDEN），响应里没有任何数据；分类不在路径里的账本是 404。 写接口不要求 {@code
 * Idempotency-Key}：它们不改资金，重复提交的结果是幂等的或者是重名、不存在的错误（设计 2.5 节）。
 */
@RestController
public class CategoryController {

  /** 账本下的分类集合（设计 2.1 节）。 */
  public static final String PATH_CATEGORIES = "/api/v1/ledgers/{ledgerId}/categories";

  /** 单个分类。 */
  public static final String PATH_CATEGORY = PATH_CATEGORIES + "/{categoryId}";

  /** 隐藏（动作按接口设计 2.1 节第 5 条用子路径表达）。 */
  public static final String PATH_CATEGORY_HIDE = PATH_CATEGORY + "/hide";

  /** 取消隐藏。 */
  public static final String PATH_CATEGORY_UNHIDE = PATH_CATEGORY + "/unhide";

  /** 合并。 */
  public static final String PATH_CATEGORY_MERGE = PATH_CATEGORY + "/merge";

  private final CategoryService categoryService;

  public CategoryController(CategoryService categoryService) {
    this.categoryService = categoryService;
  }

  /**
   * 分类列表（CAT-I04 到 I06）：默认只有状态正常的（记账表单的分类选项，BR-09）； 带了 {@code includeHidden} 连已隐藏的一起返回（管理页用，设计 2.1
   * 节）。 收入在前、支出在后，同一类型里按 {@code sortOrder}、再按标识（排序在仓储里定），层级由前端按 {@code parentId} 组成树。
   *
   * <p>operationId 显式声明：不占“list”这个名字，别的列表接口生成的 {@code operationId} 不会被顺延改名（API-C01）。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @param ledgerId 账本的标识，从路径里取
   * @param includeHidden 列表里含不含已隐藏的分类，默认不含
   * @return 分类列表
   */
  @Operation(operationId = "listCategories")
  @GetMapping(PATH_CATEGORIES)
  public CategoryListResponse list(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @RequestParam(defaultValue = "false") boolean includeHidden) {
    return new CategoryListResponse(
        categoryService.list(current.userId(), ledgerId, includeHidden));
  }

  /**
   * 新建分类（FS-TXN-02 处理逻辑第 2 步，CAT-I13 到 I27）：重名、父分类能不能挂、排序由应用服务核对。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param request 请求
   * @return 201，建好的分类
   */
  // springdoc 从 ResponseEntity.status(CREATED) 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "201", description = "建好的分类")
  @Operation(operationId = "createCategory")
  @PostMapping(value = PATH_CATEGORIES, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<CategoryResponse> create(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @Valid @RequestBody CreateCategoryRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(categoryService.create(current.userId(), ledgerId, request));
  }

  /**
   * 编辑分类（FS-TXN-02 处理逻辑第 3 步，CAT-I34 到 I49）：整体替换，没带的父分类、图标等于清掉； 已隐藏的也能编辑（验收 10）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param categoryId 分类的标识，从路径里取
   * @param request 请求
   * @return 改后的分类
   */
  @Operation(operationId = "updateCategory")
  @PutMapping(value = PATH_CATEGORY, consumes = MediaType.APPLICATION_JSON_VALUE)
  public CategoryResponse update(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @PathVariable UUID categoryId,
      @Valid @RequestBody UpdateCategoryRequest request) {
    return categoryService.update(current.userId(), ledgerId, categoryId, request);
  }

  /**
   * 隐藏分类（FS-TXN-02 处理逻辑第 4 步，CAT-I58 到 I62）：还有状态正常的下级时 422（CAT_HAS_CHILDREN）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param categoryId 分类的标识，从路径里取
   * @return 已隐藏的分类
   */
  @Operation(operationId = "hideCategory")
  @PostMapping(PATH_CATEGORY_HIDE)
  public CategoryResponse hide(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID categoryId) {
    return categoryService.hide(current.userId(), ledgerId, categoryId);
  }

  /**
   * 取消隐藏（FS-SET-02 处理逻辑第 5 步，CAT-I73 到 I76）：父分类还是已隐藏时 422（CAT_PARENT_HIDDEN）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param categoryId 分类的标识，从路径里取
   * @return 恢复后的分类
   */
  @Operation(operationId = "unhideCategory")
  @PostMapping(PATH_CATEGORY_UNHIDE)
  public CategoryResponse unhide(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID categoryId) {
    return categoryService.unhide(current.userId(), ledgerId, categoryId);
  }

  /**
   * 合并分类（FS-TXN-02 处理逻辑第 5 步，CAT-I83 到 I93）：来源名下的流水改归目标、按目标的标记重算本金金额， 来源变为已隐藏；返回来源。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param categoryId 来源分类的标识，从路径里取
   * @param request 请求（目标的标识）
   * @return 来源分类（已隐藏）
   */
  @Operation(operationId = "mergeCategory")
  @PostMapping(value = PATH_CATEGORY_MERGE, consumes = MediaType.APPLICATION_JSON_VALUE)
  public CategoryResponse merge(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @PathVariable UUID categoryId,
      @Valid @RequestBody MergeCategoryRequest request) {
    return categoryService.merge(current.userId(), ledgerId, categoryId, request);
  }

  /**
   * 删除分类（FS-TXN-02 处理逻辑第 6 步，CAT-I100 到 I105）：预置的、有下级的、名下有交易的都 422，各自的错误码； 204，没有正文。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param categoryId 分类的标识，从路径里取
   * @return 204
   */
  // springdoc 从 ResponseEntity.noContent() 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "204", description = "分类已删除，没有返回的内容")
  @Operation(operationId = "deleteCategory")
  @DeleteMapping(PATH_CATEGORY)
  public ResponseEntity<Void> delete(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID categoryId) {
    categoryService.delete(current.userId(), ledgerId, categoryId);
    return ResponseEntity.noContent().build();
  }
}
