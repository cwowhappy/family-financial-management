package io.github.cwowhappy.familyfinance.family.api;

import io.github.cwowhappy.familyfinance.family.application.FamilyService;
import io.github.cwowhappy.familyfinance.family.application.InvitationService;
import io.github.cwowhappy.familyfinance.family.application.dto.CreateFamilyRequest;
import io.github.cwowhappy.familyfinance.family.application.dto.DissolveFamilyRequest;
import io.github.cwowhappy.familyfinance.family.application.dto.DissolveFamilyResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.FamilyResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.InvitationResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.MembershipListResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.TransferAdminRequest;
import io.github.cwowhappy.familyfinance.family.application.dto.UpdateFamilyRequest;
import io.github.cwowhappy.familyfinance.shared.api.ClientRequests;
import io.github.cwowhappy.familyfinance.shared.api.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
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
 * 家庭的接口（FS-ACC-03、FS-ACC-05、FS-ACC-08，设计 2.1 节）：创建、当前、修改、成员列表、移除成员、退出、 转让管理员、解散，以及邀请的生成和查看有效（编排经
 * {@code InvitationService}）。
 *
 * <p>路径里没有家庭的标识（决策 04）：家庭用“当前用户的家庭”指代——一个用户同时最多在一个家庭里（BR-01）， 服务端按当前的用户找（权限的校验在应用服务里判，设计 2.7
 * 节）。没有状态正常的成员关系是 404， 响应里没有任何数据；成员（不是管理员）调只有管理员能做的操作是 403；路径里的成员关系标识不在本家庭时是 404， 不区分“不存在”和“在别的家庭”。
 *
 * <p>当前的用户由参数解析器按类型接进来（设计 2.4 节）；移除成员、转让管理员和解散要审计， 客户端的信息由 Controller 读出来包成 {@link
 * io.github.cwowhappy.familyfinance.shared.application.ClientInfo ClientInfo} 交给应用服务（照 {@code
 * UserController} 的做法）。写接口不要求 {@code Idempotency-Key}： 它们不改资金，重复提交的结果是幂等的或者是一个明确的错误（设计 2.1 节）。
 */
@RestController
public class FamilyController {

  /** 家庭的集合（设计 2.1 节）。 */
  public static final String PATH_FAMILIES = "/api/v1/families";

  /** 当前用户的家庭：路径里没有家庭的标识（决策 04）。 */
  public static final String PATH_CURRENT = PATH_FAMILIES + "/current";

  /** 当前家庭的成员关系。 */
  public static final String PATH_MEMBERSHIPS = PATH_CURRENT + "/memberships";

  /** 单个成员关系（移除成员的目标）。 */
  public static final String PATH_MEMBERSHIP = PATH_MEMBERSHIPS + "/{membershipId}";

  /** 自己的成员关系（退出家庭）。 */
  public static final String PATH_ME = PATH_MEMBERSHIPS + "/me";

  /** 转让管理员的入口（设计 2.1 节）。 */
  public static final String PATH_ADMIN = PATH_CURRENT + "/admin";

  /** 解散家庭的入口（设计 2.1 节）。 */
  public static final String PATH_DISSOLVE = PATH_CURRENT + "/dissolve";

  /** 当前家庭的邀请（生成、查看有效，设计 2.1 节；编排经 {@code InvitationService}）。 */
  public static final String PATH_INVITATIONS = PATH_CURRENT + "/invitations";

  /** 当前家庭的有效邀请。 */
  public static final String PATH_ACTIVE_INVITATION = PATH_INVITATIONS + "/active";

  private final FamilyService familyService;

  private final InvitationService invitationService;

  public FamilyController(FamilyService familyService, InvitationService invitationService) {
    this.familyService = familyService;
    this.invitationService = invitationService;
  }

  /**
   * 创建家庭（FS-ACC-03 处理逻辑，FAM-I04 到 I12）：已属于一个家庭是 {@code ACC_ALREADY_IN_FAMILY}（BR-01）；
   * 名称和头像的格式在请求对象上拦（FAM-I07、I08）。创建成功后当前账本已经是家庭账本。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @param request 请求
   * @return 201，建好的家庭
   */
  // springdoc 从 ResponseEntity.status(CREATED) 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "201", description = "建好的家庭")
  @Operation(operationId = "createFamily")
  @PostMapping(value = PATH_FAMILIES, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<FamilyResponse> create(
      CurrentUser current, @Valid @RequestBody CreateFamilyRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(familyService.create(current.userId(), request));
  }

  /**
   * 当前的家庭（设计 2.1 节，FAM-I13 到 I16）：家庭成员页的数据源。没有状态正常的成员关系是 404。
   *
   * @param current 当前的用户
   * @return 当前的家庭
   */
  @Operation(operationId = "getCurrentFamily")
  @GetMapping(PATH_CURRENT)
  public FamilyResponse current(CurrentUser current) {
    return familyService.current(current.userId());
  }

  /**
   * 修改家庭的名称和头像（FS-ACC-03 处理逻辑，FAM-I17 到 I19）：只有管理员能改（GR-05）， 成员是 403；名称和头像的格式在请求对象上拦（FAM-I19）。
   *
   * @param current 当前的用户
   * @param request 请求
   * @return 改完之后的家庭
   */
  @Operation(operationId = "updateFamily")
  @PutMapping(value = PATH_CURRENT, consumes = MediaType.APPLICATION_JSON_VALUE)
  public FamilyResponse update(
      CurrentUser current, @Valid @RequestBody UpdateFamilyRequest request) {
    return familyService.update(current.userId(), request);
  }

  /**
   * 家庭的成员列表（设计 2.1 节，FAM-I20、I21）：只含状态正常的成员，管理员在前，其余按加入时间、标识。
   *
   * @param current 当前的用户
   * @return 成员的列表
   */
  @Operation(operationId = "listMemberships")
  @GetMapping(PATH_MEMBERSHIPS)
  public MembershipListResponse listMemberships(CurrentUser current) {
    return familyService.listMemberships(current.userId());
  }

  /**
   * 移除成员（FS-ACC-08 处理逻辑第 2、3 步，FAM-I22 到 I27）：只有管理员能移除（GR-05）， 目标不是本家庭里状态正常的成员关系是
   * 404。移除会作废有效的邀请、解绑档案、审计。
   *
   * @param current 当前的用户（操作人）
   * @param membershipId 要移除的成员关系的标识，从路径里取
   * @param servletRequest 客户端的信息从这里读（审计用）
   * @return 204
   */
  // springdoc 从 ResponseEntity.noContent() 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "204", description = "成员已移除，没有返回的内容")
  @Operation(operationId = "removeFamilyMember")
  @DeleteMapping(PATH_MEMBERSHIP)
  public ResponseEntity<Void> removeMember(
      CurrentUser current, @PathVariable UUID membershipId, HttpServletRequest servletRequest) {
    familyService.removeMember(current.userId(), membershipId, ClientRequests.of(servletRequest));
    return ResponseEntity.noContent().build();
  }

  /**
   * 退出家庭（FS-ACC-08 处理逻辑第 1 步，FAM-I28 到 I31）：管理员不能退出（BR-04，先转让再退出）； 退出会解绑自己的档案，留下的流水原样保留；不作废邀请、不审计。
   *
   * @param current 当前的用户
   * @return 204
   */
  // springdoc 从 ResponseEntity.noContent() 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "204", description = "已退出家庭，没有返回的内容")
  @Operation(operationId = "leaveFamily")
  @DeleteMapping(PATH_ME)
  public ResponseEntity<Void> leave(CurrentUser current) {
    familyService.leave(current.userId());
    return ResponseEntity.noContent().build();
  }

  /**
   * 转让管理员（FS-ACC-05 处理逻辑第 3 步，FAM-I33 到 I38）：只有管理员能转让（GR-05）， 接任的不是本家庭里状态正常的成员关系是 404、只有一位成员是
   * {@code ACC_ADMIN_TRANSFER_LAST_MEMBER}。 转让会作废现有的有效邀请（需求 12）、审计。
   *
   * @param current 当前的用户（操作人）
   * @param request 请求（接任的成员关系的标识）
   * @param servletRequest 客户端的信息从这里读（审计用）
   * @return 转让之后的家庭（操作人的 {@code myRole} 已经是 {@code MEMBER}）
   */
  @Operation(operationId = "transferFamilyAdmin")
  @PutMapping(value = PATH_ADMIN, consumes = MediaType.APPLICATION_JSON_VALUE)
  public FamilyResponse transferAdmin(
      CurrentUser current,
      @Valid @RequestBody TransferAdminRequest request,
      HttpServletRequest servletRequest) {
    return familyService.transferAdmin(
        current.userId(), request.membershipId(), ClientRequests.of(servletRequest));
  }

  /**
   * 解散家庭（FS-ACC-09 处理逻辑，FAM-I39 到 I45）：只有管理员能解散（GR-05）， 输入的家庭名称不对是 {@code
   * ACC_DISSOLVE_NAME_MISMATCH}。解散不可恢复： 成员关系全部结束、邀请作废、家庭账本连同它的数据物理删除（设计 3.3 节的次序，决策 06）、审计。
   *
   * @param current 当前的用户（操作人）
   * @param request 请求（输入的家庭名称）
   * @param servletRequest 客户端的信息从这里读（审计用）
   * @return 空对象（解散成功之后没有家庭的数据可回）
   */
  @Operation(operationId = "dissolveFamily")
  @PostMapping(value = PATH_DISSOLVE, consumes = MediaType.APPLICATION_JSON_VALUE)
  public DissolveFamilyResponse dissolve(
      CurrentUser current,
      @Valid @RequestBody DissolveFamilyRequest request,
      HttpServletRequest servletRequest) {
    familyService.dissolve(current.userId(), request, ClientRequests.of(servletRequest));
    return new DissolveFamilyResponse();
  }

  /**
   * 生成邀请（FS-ACC-04 处理逻辑第 1、2 步，INV-I03 到 I06）：只有管理员能生成（GR-05）； 家庭满 10 人是 {@code
   * ACC_MEMBER_LIMIT_EXCEEDED}。重新生成会作废旧的邀请（两步保存，设计 1.2 节）、审计。
   *
   * @param current 当前的用户（操作人）
   * @param servletRequest 客户端的信息从这里读（审计用）
   * @return 201，生成的邀请
   */
  // springdoc 从 ResponseEntity.status(CREATED) 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "201", description = "生成的邀请")
  @Operation(operationId = "issueFamilyInvitation")
  @PostMapping(PATH_INVITATIONS)
  public ResponseEntity<InvitationResponse> issueInvitation(
      CurrentUser current, HttpServletRequest servletRequest) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(invitationService.issue(current.userId(), ClientRequests.of(servletRequest)));
  }

  /**
   * 查看当前有效的邀请（设计 2.1 节，INV-I07、I10 到 I12）：只有管理员能看（GR-05）； 没有有效邀请（包括过期的——按无效处理、不改状态）是 404。
   *
   * @param current 当前的用户
   * @return 有效的邀请
   */
  @Operation(operationId = "getActiveFamilyInvitation")
  @GetMapping(PATH_ACTIVE_INVITATION)
  public InvitationResponse activeInvitation(CurrentUser current) {
    return invitationService.active(current.userId());
  }
}
