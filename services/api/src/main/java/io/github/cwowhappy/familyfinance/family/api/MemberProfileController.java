package io.github.cwowhappy.familyfinance.family.api;

import io.github.cwowhappy.familyfinance.family.application.MemberProfileService;
import io.github.cwowhappy.familyfinance.family.application.dto.MemberProfileListResponse;
import io.github.cwowhappy.familyfinance.family.application.dto.MemberProfileRequest;
import io.github.cwowhappy.familyfinance.family.application.dto.MemberProfileResponse;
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
 * 成员档案的接口（FS-ACC-06，设计 2.3 节）：列表、新增、修改、归档、取消归档、删除六个， 都挂在当前家庭的档案集合下。
 *
 * <p>路径里没有家庭的标识（决策 04）：家庭用“当前用户的家庭”指代——一个用户同时最多在一个家庭里（BR-01）， 服务端按当前的用户找（权限的校验在应用服务里判，设计 2.7
 * 节）。没有状态正常的成员关系是 404， 响应里没有任何数据；管理员和成员都能做这六个操作（设计 1.3 节），只读的成员按权限矩阵（GR-05） 只能看列表，写接口是
 * 403；路径里的档案标识不在本家庭时是 404， 不区分“不存在”和“在别的家庭”。
 *
 * <p>当前的用户由参数解析器按类型接进来（设计 2.4 节）。写接口不要求 {@code Idempotency-Key}： 它们不改资金，重复提交的结果是幂等的或者是一个明确的错误（设计
 * 2.1 节）。
 */
@RestController
public class MemberProfileController {

  /** 当前家庭的成员档案集合（设计 2.3 节）。 */
  public static final String PATH_MEMBER_PROFILES =
      FamilyController.PATH_CURRENT + "/member-profiles";

  /** 单个成员档案（修改、归档、取消归档、删除的目标）。 */
  public static final String PATH_MEMBER_PROFILE = PATH_MEMBER_PROFILES + "/{profileId}";

  /** 归档的入口（设计 2.3 节）。 */
  public static final String PATH_ARCHIVE = PATH_MEMBER_PROFILE + "/archive";

  /** 取消归档的入口（设计 2.3 节）。 */
  public static final String PATH_UNARCHIVE = PATH_MEMBER_PROFILE + "/unarchive";

  private final MemberProfileService memberProfileService;

  public MemberProfileController(MemberProfileService memberProfileService) {
    this.memberProfileService = memberProfileService;
  }

  /**
   * 成员档案的列表（设计 2.3 节，PROF-I02、I03）：状态正常的在前、已归档的在后，各自按创建时间、标识； {@code includeArchived} 为真时已归档的也在。
   *
   * @param current 当前的用户（过滤器认证之后放进安全上下文的）
   * @param includeArchived 是否包含已归档的档案，缺省不含
   * @return 档案的列表
   */
  @Operation(operationId = "listMemberProfiles")
  @GetMapping(PATH_MEMBER_PROFILES)
  public MemberProfileListResponse list(
      CurrentUser current,
      @RequestParam(name = "includeArchived", defaultValue = "false") boolean includeArchived) {
    return memberProfileService.list(current.userId(), includeArchived);
  }

  /**
   * 新增成员档案（FS-ACC-06 处理逻辑第 2 步，PROF-I04 到 I08）：家庭的档案上限（20 个，ACC-R01）由应用服务核对，
   * 姓名和出生日期的格式在请求对象上拦、聚合里再断言。
   *
   * @param current 当前的用户（创建人）
   * @param request 请求
   * @return 201，建好的档案
   */
  // springdoc 从 ResponseEntity.status(CREATED) 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "201", description = "建好的档案")
  @Operation(operationId = "createMemberProfile")
  @PostMapping(value = PATH_MEMBER_PROFILES, consumes = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<MemberProfileResponse> create(
      CurrentUser current, @Valid @RequestBody MemberProfileRequest request) {
    return ResponseEntity.status(HttpStatus.CREATED)
        .body(memberProfileService.create(current.userId(), request));
  }

  /**
   * 修改成员档案（FS-ACC-06 处理逻辑，PROF-I09 到 I12）：整体替换——没带的字段按缺省值和空写回去； 档案不在本家庭是 404；已归档的档案也能改。
   *
   * @param current 当前的用户
   * @param profileId 要修改的档案的标识，从路径里取
   * @param request 请求
   * @return 改完之后的档案
   */
  @Operation(operationId = "updateMemberProfile")
  @PutMapping(value = PATH_MEMBER_PROFILE, consumes = MediaType.APPLICATION_JSON_VALUE)
  public MemberProfileResponse update(
      CurrentUser current,
      @PathVariable UUID profileId,
      @Valid @RequestBody MemberProfileRequest request) {
    return memberProfileService.update(current.userId(), profileId, request);
  }

  /**
   * 归档成员档案（FS-ACC-06 处理逻辑第 2 步，PROF-I13 到 I16）：绑定中的档案不能归档 （{@code ACC_PROFILE_IN_USE}）；归档是状态，数据保留。
   *
   * @param current 当前的用户
   * @param profileId 要归档的档案的标识，从路径里取
   * @return 归档之后的档案
   */
  @Operation(operationId = "archiveMemberProfile")
  @PostMapping(PATH_ARCHIVE)
  public MemberProfileResponse archive(CurrentUser current, @PathVariable UUID profileId) {
    return memberProfileService.archive(current.userId(), profileId);
  }

  /**
   * 取消归档（FS-ACC-06 处理逻辑第 2 步，PROF-I15、I16）：档案回到状态正常。
   *
   * @param current 当前的用户
   * @param profileId 要取消归档的档案的标识，从路径里取
   * @return 取消归档之后的档案
   */
  @Operation(operationId = "unarchiveMemberProfile")
  @PostMapping(PATH_UNARCHIVE)
  public MemberProfileResponse unarchive(CurrentUser current, @PathVariable UUID profileId) {
    return memberProfileService.unarchive(current.userId(), profileId);
  }

  /**
   * 删除成员档案（FS-ACC-06 处理逻辑第 3 步，PROF-I17 到 I20）：物理删除，绑定中或名下有流水（含已删除还没清除的， GR-19）是 {@code
   * ACC_PROFILE_IN_USE}；档案不在本家庭是 404。
   *
   * @param current 当前的用户
   * @param profileId 要删除的档案的标识，从路径里取
   * @return 204
   */
  // springdoc 从 ResponseEntity.noContent() 推断不出状态码，默认写成 200，这里显式声明（API-C01）
  @ApiResponse(responseCode = "204", description = "档案已删除，没有返回的内容")
  @Operation(operationId = "deleteMemberProfile")
  @DeleteMapping(PATH_MEMBER_PROFILE)
  public ResponseEntity<Void> delete(CurrentUser current, @PathVariable UUID profileId) {
    memberProfileService.delete(current.userId(), profileId);
    return ResponseEntity.noContent().build();
  }
}
