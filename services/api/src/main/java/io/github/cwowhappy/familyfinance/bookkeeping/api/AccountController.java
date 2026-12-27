package io.github.cwowhappy.familyfinance.bookkeeping.api;

import io.github.cwowhappy.familyfinance.bookkeeping.application.AccountService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.AccountResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.CreateAccountRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.UpdateAccountRequest;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 资金账户的接口（FS-ACT-01 到 04，设计 2.1 节）：列表、新建、详情、编辑、归档和取消归档。 账本的标识只从路径里取（接口设计 2.1 节第 3
 * 条），当前的用户由参数解析器按类型接进来（设计 2.4 节）。
 *
 * <p>权限的校验在应用服务里判（GR-02、GR-03；设计 2.5 节）：读的用 {@code READ}，写的用 {@code MANAGE_ACCOUNT}， 账本不存在或不是自己的都是
 * 403，响应里没有任何数据；账户不在路径里的账本是 404。
 */
@RestController
public class AccountController {

  /** 账本下的账户集合（设计 2.1 节）。 */
  public static final String PATH_ACCOUNTS = "/api/v1/ledgers/{ledgerId}/accounts";

  /** 单个账户。 */
  public static final String PATH_ACCOUNT = PATH_ACCOUNTS + "/{accountId}";

  /** 归档（动作按接口设计 2.1 节第 5 条用子路径表达）。 */
  public static final String PATH_ARCHIVE = PATH_ACCOUNT + "/archive";

  /** 取消归档。 */
  public static final String PATH_UNARCHIVE = PATH_ACCOUNT + "/unarchive";

  private final AccountService accountService;

  public AccountController(AccountService accountService) {
    this.accountService = accountService;
  }

  /**
   * 账户的列表（FS-ACT-03，ACT-I05 到 I07）：items 按 {@code includeArchived} 决定含不含已归档的， totals
   * 永远是全部账户（含已归档）的合计。
   *
   * <p>operationId 显式声明：不占“list”这个名字，账本和会话的列表接口生成的 {@code operationId} 就不会被顺延改名（API-C01）。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @param ledgerId 账本的标识，从路径里取
   * @param includeArchived 列表里含不含已归档的账户，默认不含
   * @return 账户的列表和两项合计
   */
  @Operation(operationId = "listAccounts")
  @GetMapping(PATH_ACCOUNTS)
  public AccountListResponse list(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @RequestParam(defaultValue = "false") boolean includeArchived) {
    return accountService.list(current.userId(), ledgerId, includeArchived);
  }

  /**
   * 新建账户（FS-ACT-01，ACT-I11 到 I20）：缺省值和重名、币种的校验在应用服务里。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param request 请求
   * @return 201，建好的账户
   */
  // springdoc 从 ResponseEntity.status(CREATED) 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "201", description = "建好的账户")
  @PostMapping(value = PATH_ACCOUNTS, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<AccountResponse> create(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @Valid @RequestBody CreateAccountRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(accountService.create(current.userId(), ledgerId, request));
  }

  /**
   * 账户的详情（ACT-I24、I25）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param accountId 账户的标识，从路径里取
   * @return 账户
   */
  @Operation(operationId = "getAccount")
  @GetMapping(PATH_ACCOUNT)
  public AccountResponse detail(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID accountId) {
    return accountService.get(current.userId(), ledgerId, accountId);
  }

  /**
   * 编辑账户（FS-ACT-01，ACT-I29 到 I38）：整体替换，类型、币种、期初和排序必填（不改就传原值）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param accountId 账户的标识，从路径里取
   * @param request 请求
   * @return 改后的账户
   */
  @PutMapping(value = PATH_ACCOUNT, consumes = MediaType.APPLICATION_JSON_VALUE)
  public AccountResponse update(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @PathVariable UUID accountId,
      @Valid @RequestBody UpdateAccountRequest request) {
    return accountService.update(current.userId(), ledgerId, accountId, request);
  }

  /**
   * 归档（FS-ACT-04，ACT-I42 到 I45）：204，没有正文。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param accountId 账户的标识，从路径里取
   * @return 204
   */
  // springdoc 从 ResponseEntity.noContent() 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "204", description = "账户已归档，没有返回的内容")
  @PostMapping(PATH_ARCHIVE)
  public ResponseEntity<Void> archive(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID accountId) {
    accountService.archive(current.userId(), ledgerId, accountId);
    return ResponseEntity.noContent().build();
  }

  /**
   * 取消归档（FS-ACT-04 第 5 步，ACT-I46 到 I47）：204，没有正文。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param accountId 账户的标识，从路径里取
   * @return 204
   */
  @ApiResponse(responseCode = "204", description = "账户已恢复，没有返回的内容")
  @PostMapping(PATH_UNARCHIVE)
  public ResponseEntity<Void> unarchive(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID accountId) {
    accountService.unarchive(current.userId(), ledgerId, accountId);
    return ResponseEntity.noContent().build();
  }
}
