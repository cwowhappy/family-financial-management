package io.github.cwowhappy.familyfinance.bookkeeping.api;

import io.github.cwowhappy.familyfinance.bookkeeping.application.TransactionDefaultsService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.TransactionService;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.RecordTransactionRequest;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.RecordTransactionResult;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionDefaultsResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionListResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.application.dto.TransactionResponse;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionFilter;
import io.github.cwowhappy.familyfinance.bookkeeping.domain.TransactionType;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 交易的接口（FS-TXN-01、03、06，设计 2.2 节）：流水列表、记一笔、详情、编辑和删除。 账本的标识只从路径里取（接口设计 2.1 节第 3
 * 条），当前的用户由参数解析器按类型接进来（设计 2.4 节）。
 *
 * <p>权限的校验在应用服务里判（GR-02、GR-03；设计 2.5 节）：读的用 {@code READ}，记账用 {@code RECORD_TRANSACTION}， 改和删用
 * {@code MODIFY_TRANSACTION}。记一笔要求 {@code Idempotency-Key} 请求头（接口设计第 6 章）—— 缺了由应用服务抛 {@code
 * VALIDATION_FAILED} （不用 {@code required = true}：缺请求头的异常 {@code GlobalExceptionHandler} 不处理，会变成
 * 500）。
 */
@RestController
public class TransactionController {

  /** 账本下的交易集合（设计 2.2 节）。 */
  public static final String PATH_TRANSACTIONS = "/api/v1/ledgers/{ledgerId}/transactions";

  /** 单个交易。 */
  public static final String PATH_TRANSACTION = PATH_TRANSACTIONS + "/{transactionId}";

  /** 记账的默认值（设计 2.2 节）：账本下的一个只读资源。 */
  public static final String PATH_TRANSACTION_DEFAULTS =
      "/api/v1/ledgers/{ledgerId}/transaction-defaults";

  private final TransactionService transactionService;

  private final TransactionDefaultsService transactionDefaultsService;

  public TransactionController(
      TransactionService transactionService,
      TransactionDefaultsService transactionDefaultsService) {
    this.transactionService = transactionService;
    this.transactionDefaultsService = transactionDefaultsService;
  }

  /**
   * 流水的列表（FS-TXN-05，TXN-I05 到 I09；F-003 的查找 SRCH-I04 到 I28）：按交易日期倒序、记账时间倒序、标识倒序； 条件之间是“并且” （设计 2.3
   * 节），可多选的 {@code accountId}、{@code categoryId}、{@code type}、{@code memberProfileId} 之内是“或者”——
   * 同一个参数重复出现就全收（决策 08： {@code accountId} 从单个改成可重复，只传一个的调用方不受影响；{@code memberProfileId} 是 F-004
   * 加的，照 {@code accountId} 的写法）。 关键词最长 200，日期和金额的区间前后颠倒 由应用服务拦成 {@code VALIDATION_FAILED} 的 {@code
   * RANGE}。响应在总数之外带收入、支出两个合计。
   *
   * <p>operationId 显式声明：不占“list”这个名字，别的列表接口生成的 {@code operationId} 不会被顺延改名（API-C01）。 约束不满足时 Spring
   * 抛 {@code HandlerMethodValidationException}（这个版本不需要 {@code @Validated}， 由 {@code
   * GlobalExceptionHandler} 转成 422，TXN-I08）； 参数的值转换不了（类型、标识、日期的写法不对）抛 {@code
   * MethodArgumentTypeMismatchException}， 也是 422（SRCH-I26）。日期参数没有可参照的先例， 显式声明 ISO 的 {@code
   * yyyy-MM-dd}。
   *
   * <p>{@code TransactionFilter.of} 在这里调（接口边缘的规范化），应用服务收的是规范化的条件。接口层可以引用领域类型 （代码规范 3.6 说的是应用服务返回给
   * Controller 的一律是 DTO，入参不受这条限制）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param accountId 只看这些账户的流水（转出转入都算），可空、可重复
   * @param categoryId 只看这些分类及其下级（含已隐藏的下级）的流水，可空、可重复
   * @param memberProfileId 只看这些成员档案的流水（F-004 设计 2.4 节；验收 38），可空、可重复
   * @param type 只看这些类型的流水，可空、可重复
   * @param keyword 备注或分类、账户名称的包含，不区分大小写，最长 200 字，可空
   * @param dateFrom 交易日期区间的起点，闭区间，可空
   * @param dateTo 交易日期区间的终点，闭区间，可空
   * @param amountMin 原币金额区间的起点，闭区间，可空
   * @param amountMax 原币金额区间的终点，闭区间，可空
   * @param principal 本金往来：{@code true} 只看是，{@code false} 只看不是，可空是全部
   * @param page 第几页，从 1 起，最大 10000（服务端上限，F-003 遗留 6：防超大页码的无意义扫库）
   * @param pageSize 每页几条，默认 20，最大 100
   * @return 一页交易、总数和两个合计
   */
  @Operation(operationId = "listTransactions")
  @GetMapping(PATH_TRANSACTIONS)
  public TransactionListResponse list(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @RequestParam(required = false) List<UUID> accountId,
      @RequestParam(required = false) List<UUID> categoryId,
      @RequestParam(required = false) List<UUID> memberProfileId,
      @RequestParam(required = false) List<TransactionType> type,
      @RequestParam(required = false) @Size(max = 200) String keyword,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate dateFrom,
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
          LocalDate dateTo,
      @RequestParam(required = false) BigDecimal amountMin,
      @RequestParam(required = false) BigDecimal amountMax,
      @RequestParam(required = false) Boolean principal,
      @RequestParam(defaultValue = "1") @Min(1) @Max(10000) int page,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int pageSize) {
    TransactionFilter filter =
        TransactionFilter.of(
            accountId,
            categoryId,
            type,
            keyword,
            dateFrom,
            dateTo,
            amountMin,
            amountMax,
            principal,
            memberProfileId);
    return transactionService.list(current.userId(), ledgerId, filter, page, pageSize);
  }

  /**
   * 记账的默认值（FS-TXN-01 第 1 步的默认值，决策 07；TXN-I55 到 TXN-I58a）：三个类型各算各的， 推导和退路的规则在应用服务里。
   *
   * <p>operationId 显式声明：不占“get”这个名字，别的详情接口生成的 {@code operationId} 不会被顺延改名（API-C01）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @return 三个类型的默认账户和分类
   */
  @Operation(operationId = "getTransactionDefaults")
  @GetMapping(PATH_TRANSACTION_DEFAULTS)
  public TransactionDefaultsResponse defaults(CurrentUser current, @PathVariable UUID ledgerId) {
    return transactionDefaultsService.current(current.userId(), ledgerId);
  }

  /**
   * 记一笔（FS-TXN-01、FS-TXN-03，TXN-I11 到 I37）：收入、支出或转账。 带过幂等键的重复请求返回第一次的结果——同一个键同样的内容返回存下的状态码和正文 （正文是
   * jsonb 读回来的文本，键的顺序和空白被 PostgreSQL 重排过，原样返回）， {@code Content-Type} 设成 {@code application/json}（返回
   * String 时 Spring 默认是 text/plain）。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param idempotencyKey 幂等键，客户端生成的 UUID；缺了或不是 UUID 由应用服务抛 VALIDATION_FAILED
   * @param request 请求；{@link RecordRawBody} 让 {@link RawBodyCachingAdvice} 把原始正文留下来（指纹的输入）
   * @param servletRequest 读原始正文用的请求属性（advice 放进去的）
   * @return 201 和记好的交易；重复请求时是存下的第一次的结果
   */
  // springdoc 从 ResponseEntity.status(CREATED) 推断不出状态码，默认写成 200；返回类型是“新建或存下的结果”，
  // 201 的正文用注解钉成交易对象（API-C01；调整一：重复的请求返回存下的正文文本）
  @Operation(operationId = "recordTransaction")
  @ApiResponse(
      responseCode = "201",
      description = "记好的交易；带过幂等键的重复请求返回第一次的结果",
      content =
          @Content(
              mediaType = "application/json",
              schema = @Schema(implementation = TransactionResponse.class)))
  @PostMapping(value = PATH_TRANSACTIONS, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> record(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @RequestHeader(value = "Idempotency-Key", required = false)
          @Parameter(
              in = ParameterIn.HEADER,
              description = "幂等键：客户端生成的 UUID；重复的请求带同样的键和内容返回第一次的结果",
              required = true)
          String idempotencyKey,
      @Valid @RequestBody @RecordRawBody RecordTransactionRequest request,
      HttpServletRequest servletRequest) {
    RecordTransactionResult result =
        transactionService.record(
            current.userId(),
            ledgerId,
            request,
            idempotencyKey,
            "POST",
            pathOf(ledgerId),
            (String) servletRequest.getAttribute(RawBodyCachingAdvice.RAW_BODY_ATTRIBUTE));
    if (result.created() != null) {
      return ResponseEntity.status(HttpStatus.CREATED).body(result.created());
    }
    return ResponseEntity.status(result.storedStatus())
        .contentType(MediaType.APPLICATION_JSON)
        .body(result.storedBody());
  }

  /**
   * 流水的详情（TXN-I41、I42）：已删除的和不存在的一样是 404。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param transactionId 交易的标识，从路径里取
   * @return 交易
   */
  @Operation(operationId = "getTransaction")
  @GetMapping(PATH_TRANSACTION)
  public TransactionResponse detail(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID transactionId) {
    return transactionService.get(current.userId(), ledgerId, transactionId);
  }

  /**
   * 编辑流水（FS-TXN-06，TXN-I43 到 I47）：整体替换，类型必须和原来一样。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param transactionId 交易的标识，从路径里取
   * @param request 请求
   * @return 改后的交易
   */
  @Operation(operationId = "updateTransaction")
  @PutMapping(value = PATH_TRANSACTION, consumes = MediaType.APPLICATION_JSON_VALUE)
  public TransactionResponse update(
      CurrentUser current,
      @PathVariable UUID ledgerId,
      @PathVariable UUID transactionId,
      @Valid @RequestBody RecordTransactionRequest request) {
    return transactionService.update(current.userId(), ledgerId, transactionId, request);
  }

  /**
   * 删除流水（FS-TXN-06 第 4 步；GR-18）：逻辑删除，204，没有正文。
   *
   * @param current 当前的用户
   * @param ledgerId 账本的标识，从路径里取
   * @param transactionId 交易的标识，从路径里取
   * @return 204
   */
  // springdoc 从 ResponseEntity.noContent() 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "204", description = "交易已删除，没有返回的内容")
  @Operation(operationId = "deleteTransaction")
  @DeleteMapping(PATH_TRANSACTION)
  public ResponseEntity<Void> delete(
      CurrentUser current, @PathVariable UUID ledgerId, @PathVariable UUID transactionId) {
    transactionService.delete(current.userId(), ledgerId, transactionId);
    return ResponseEntity.noContent().build();
  }

  /** 记一笔的指纹路径：路径常量拼上账本的标识，不从请求里取（调整一；路径带账本的标识，同一个键不能跨账本拿到第一次的结果）。 */
  private static String pathOf(UUID ledgerId) {
    return PATH_TRANSACTIONS.replace("{ledgerId}", ledgerId.toString());
  }
}
