package io.github.cwowhappy.familyfinance.bookkeeping.api;

import io.github.cwowhappy.familyfinance.bookkeeping.application.CategoryQueryService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CategoryListResponse;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 分类的只读接口（BR-09、FS-TXN-01，设计 2.2 节）：记账表单的分类选项。 分类的管理接口（新增、编辑、隐藏、合并）到 F-003（FS-TXN-02），这个 feature
 * 只有列表这一个。 账本的标识只从路径里取（接口设计 2.1 节第 3 条），当前的用户由参数解析器按类型接进来（设计 2.4 节）。
 *
 * <p>权限的校验在应用服务里判（GR-02、GR-03；设计 2.5 节）：读的用 {@code READ}， 账本不存在或不是自己的都是 403，响应里没有任何数据。
 */
@RestController
public class CategoryController {

  /** 账本下的分类集合（设计 2.2 节）。 */
  public static final String PATH_CATEGORIES = "/api/v1/ledgers/{ledgerId}/categories";

  private final CategoryQueryService categoryQueryService;

  public CategoryController(CategoryQueryService categoryQueryService) {
    this.categoryQueryService = categoryQueryService;
  }

  /**
   * 分类列表（TXN-I51 到 TXN-I54）：只有没有隐藏的；收入在前、支出在后，同一类型里按 {@code sortOrder}。
   *
   * <p>operationId 显式声明：不占“list”这个名字，别的列表接口生成的 {@code operationId} 不会被顺延改名（API-C01）。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @param ledgerId 账本的标识，从路径里取
   * @return 分类列表
   */
  @Operation(operationId = "listCategories")
  @GetMapping(PATH_CATEGORIES)
  public CategoryListResponse list(CurrentUser current, @PathVariable UUID ledgerId) {
    return new CategoryListResponse(categoryQueryService.listActive(current.userId(), ledgerId));
  }
}
