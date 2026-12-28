import type { ReactElement } from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { InvitationCheckResponse } from "@/lib/api/types.gen";
import { acceptInvitation, checkInvitation } from "../api";
import { formatInvitationExpiry } from "./InvitationPanel";
import { JoinFamilyForm } from "./JoinFamilyForm";

// 跳转换成替身：加入成功后去了哪里，看替身收到了什么地址
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, refresh, push: vi.fn() }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({
  checkInvitation: vi.fn(),
  acceptInvitation: vi.fn(),
}));

const XIAOZHANG_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c80";

/** WEB-U24 的 check 结果：张家，还有一份没绑定的档案 小张（子女）。 */
function aCheckResult(
  overrides: Partial<InvitationCheckResponse> = {},
): InvitationCheckResponse {
  return {
    familyName: "张家",
    expiresAt: "2027-01-03T08:00:00Z",
    unboundProfiles: [
      { id: XIAOZHANG_ID, name: "小张", relationship: "CHILD" },
    ],
    ...overrides,
  };
}

/** 测试用的渲染：提示从 antd 的 App 上下文取，包上真正的提供者。 */
function renderForm(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
    </ConfigProvider>,
  );
}

/** 等核对完成、表单出现（check 的替身要在渲染前安排好）。 */
async function waitForReady() {
  await waitFor(() => expect(checkInvitation).toHaveBeenCalled());
  await screen.findByRole("button", { name: "加入" });
}

describe("加入页的表单（WEB-U24 到 WEB-U28、WEB-U44 的第四个表单）", () => {
  beforeEach(() => {
    vi.mocked(checkInvitation).mockReset();
    vi.mocked(acceptInvitation).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  it("地址里没有 code：提示“邀请码不能为空”和去家庭页的链接，不调 check（WEB-U27）", async () => {
    renderForm(<JoinFamilyForm code="" nickname="爱丽丝" />);

    expect(await screen.findByText("邀请码不能为空")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "去家庭页" })).toHaveAttribute(
      "href",
      "/family",
    );
    expect(checkInvitation).not.toHaveBeenCalled();
    expect(acceptInvitation).not.toHaveBeenCalled();
  });

  it("地址是 /join?code=abcd-efgh：check 正文里的码规范化成 ABCDEFGH，显示家庭名称和有效期至，默认选“绑定已有的档案”（WEB-U24）", async () => {
    vi.mocked(checkInvitation).mockResolvedValue(aCheckResult());
    renderForm(<JoinFamilyForm code="abcd-efgh" nickname="爱丽丝" />);
    await waitForReady();

    expect(checkInvitation).toHaveBeenCalledTimes(1);
    expect(checkInvitation).toHaveBeenCalledWith({ code: "ABCDEFGH" });
    // 家庭名称和有效期至（时间用页面自己的格式化函数算出来再比）
    expect(screen.getByText("张家")).toBeInTheDocument();
    expect(
      screen.getByText(
        `有效期至：${formatInvitationExpiry("2027-01-03T08:00:00Z")}`,
      ),
    ).toBeInTheDocument();
    // 两种选择，默认选“绑定已有的档案”
    const existing = screen.getByRole("radio", { name: "绑定已有的档案" });
    expect(existing).toBeInTheDocument();
    expect(existing).toBeEnabled();
    expect(existing).toBeChecked();
    expect(screen.getByRole("radio", { name: "新建档案" })).toBeInTheDocument();
    // 下拉里是还没绑定的档案：小张（子女）
    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: "档案" }));
    expect(
      await screen.findByRole("option", { name: "小张（子女）" }),
    ).toBeInTheDocument();
  });

  it("切到“新建档案”：姓名预填当前用户的昵称，与本人关系默认“其他”（WEB-U24）", async () => {
    vi.mocked(checkInvitation).mockResolvedValue(aCheckResult());
    renderForm(<JoinFamilyForm code="ABCDEFGH" nickname="爱丽丝" />);
    await waitForReady();

    const user = userEvent.setup();
    await user.click(screen.getByRole("radio", { name: "新建档案" }));

    expect(screen.getByLabelText("姓名")).toHaveValue("爱丽丝");
    await user.click(screen.getByRole("combobox", { name: "与本人关系" }));
    const other = await screen.findByRole("option", { name: "其他" });
    expect(other).toHaveAttribute("aria-selected", "true");
  });

  it("家庭里没有未绑定的档案：“绑定已有的档案”选不了，默认选“新建档案”（WEB-U25）", async () => {
    vi.mocked(checkInvitation).mockResolvedValue(
      aCheckResult({ unboundProfiles: [] }),
    );
    renderForm(<JoinFamilyForm code="ABCDEFGH" nickname="爱丽丝" />);
    await waitForReady();

    expect(
      screen.getByRole("radio", { name: "绑定已有的档案" }),
    ).toBeDisabled();
    expect(screen.getByRole("radio", { name: "新建档案" })).toBeChecked();
    expect(screen.getByLabelText("姓名")).toHaveValue("爱丽丝");
    expect(
      screen.queryByRole("combobox", { name: "档案" }),
    ).not.toBeInTheDocument();
  });

  it.each([
    ["ACC_INVITATION_INVALID", "邀请已过期或已失效，请联系管理员重新生成"],
    ["ACC_ALREADY_IN_FAMILY", "请先退出当前家庭"],
    ["ACC_MEMBER_LIMIT_EXCEEDED", "家庭已满"],
    ["VALIDATION_FAILED", "邀请码格式不对"],
  ])(
    "check 返回 %s：显示“%s”和去家庭页的链接，不显示家庭名称（WEB-U26）",
    async (errorCode, expected) => {
      vi.mocked(checkInvitation).mockRejectedValue(
        new ApiError(errorCode, "接口的整体说明"),
      );
      renderForm(<JoinFamilyForm code="ABCDEFGH" nickname="爱丽丝" />);

      expect(await screen.findByText(expected)).toBeInTheDocument();
      expect(screen.getByRole("link", { name: "去家庭页" })).toHaveAttribute(
        "href",
        "/family",
      );
      expect(screen.queryByText("张家")).not.toBeInTheDocument();
      expect(
        screen.queryByRole("button", { name: "加入" }),
      ).not.toBeInTheDocument();
    },
  );

  it("其余的错误码显示接口给的说明（WEB-U26）", async () => {
    vi.mocked(checkInvitation).mockRejectedValue(
      new ApiError("ACC_PROFILE_NOT_BINDABLE", "这个档案不能绑定"),
    );
    renderForm(<JoinFamilyForm code="ABCDEFGH" nickname="爱丽丝" />);

    expect(await screen.findByText("这个档案不能绑定")).toBeInTheDocument();
  });

  it("绑定已有的档案加入：调 accept 一次、正文是码加 profileId，成功后转到首页并提示一次“已加入 张家”（WEB-U28）", async () => {
    vi.mocked(checkInvitation).mockResolvedValue(aCheckResult());
    vi.mocked(acceptInvitation).mockResolvedValue({
      familyId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60",
      ledgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f",
    });
    // 码给的是没规范化的写法：accept 的正文里要是规范化之后的（和 check 一样）
    renderForm(<JoinFamilyForm code=" abcd-efgh " nickname="爱丽丝" />);
    await waitForReady();

    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: "档案" }));
    await user.click(
      await screen.findByRole("option", { name: "小张（子女）" }),
    );
    await user.click(screen.getByRole("button", { name: "加入" }));

    await waitFor(() => expect(acceptInvitation).toHaveBeenCalledTimes(1));
    expect(acceptInvitation).toHaveBeenCalledWith({
      code: "ABCDEFGH",
      profileId: XIAOZHANG_ID,
    });
    expect(await screen.findByText("已加入 张家")).toBeInTheDocument();
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("新建档案加入：正文是码加 newProfile（姓名去掉首尾空白、关系默认“其他”），成功后转到首页（WEB-U28）", async () => {
    vi.mocked(checkInvitation).mockResolvedValue(
      aCheckResult({ unboundProfiles: [] }),
    );
    vi.mocked(acceptInvitation).mockResolvedValue({
      familyId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60",
      ledgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f",
    });
    renderForm(<JoinFamilyForm code="ABCDEFGH" nickname="爱丽丝" />);
    await waitForReady();

    const user = userEvent.setup();
    await user.clear(screen.getByLabelText("姓名"));
    await user.type(screen.getByLabelText("姓名"), " 李四 ");
    await user.click(screen.getByRole("button", { name: "加入" }));

    await waitFor(() => expect(acceptInvitation).toHaveBeenCalledTimes(1));
    expect(acceptInvitation).toHaveBeenCalledWith({
      code: "ABCDEFGH",
      newProfile: { name: "李四", relationship: "OTHER" },
    });
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
  });

  it("accept 失败：说明显示在表单上方，留在页面上、可以再提交（WEB-U28）", async () => {
    vi.mocked(checkInvitation).mockResolvedValue(aCheckResult());
    vi.mocked(acceptInvitation).mockRejectedValue(
      new ApiError("ACC_PROFILE_LIMIT_EXCEEDED", "家庭最多 20 个档案"),
    );
    renderForm(<JoinFamilyForm code="ABCDEFGH" nickname="爱丽丝" />);
    await waitForReady();

    const user = userEvent.setup();
    await user.click(screen.getByRole("combobox", { name: "档案" }));
    await user.click(
      await screen.findByRole("option", { name: "小张（子女）" }),
    );
    await user.click(screen.getByRole("button", { name: "加入" }));

    const message = await screen.findByText("家庭最多 20 个档案");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(replace).not.toHaveBeenCalled();
    // 留在页面上：按钮恢复可用，可以再提交
    expect(screen.getByRole("button", { name: "加入" })).toBeEnabled();
  });

  it("绑定已有的档案但没选档案就点加入：提示选择，不调接口（WEB-U28 的守卫）", async () => {
    vi.mocked(checkInvitation).mockResolvedValue(aCheckResult());
    renderForm(<JoinFamilyForm code="ABCDEFGH" nickname="爱丽丝" />);
    await waitForReady();

    const user = userEvent.setup();
    await user.click(screen.getByRole("button", { name: "加入" }));

    expect(await screen.findByText("请选择要绑定的档案")).toBeInTheDocument();
    expect(acceptInvitation).not.toHaveBeenCalled();
  });

  it("提交中再触发一次提交事件：accept 只被调一次，成功后照旧转到首页（WEB-U44 的第四个表单）", async () => {
    vi.mocked(checkInvitation).mockResolvedValue(
      aCheckResult({ unboundProfiles: [] }),
    );
    let resolveAccept!: (value: { familyId: string; ledgerId: string }) => void;
    vi.mocked(acceptInvitation).mockImplementation(
      () =>
        new Promise<{ familyId: string; ledgerId: string }>((resolve) => {
          resolveAccept = resolve;
        }),
    );
    const view = renderForm(
      <JoinFamilyForm code="ABCDEFGH" nickname="爱丽丝" />,
    );
    await waitForReady();

    const user = userEvent.setup();
    await user.type(screen.getByLabelText("姓名"), "李四");
    // 在输入框里按回车提交（隐式提交会去点默认的提交按钮）
    await user.type(screen.getByLabelText("姓名"), "{enter}");
    await waitFor(() => expect(acceptInvitation).toHaveBeenCalledTimes(1));
    // 提交函数还没有返回时再触发一次提交：把回车会派发的 submit 事件直接
    // 派发到表单上（这一刻按钮已禁用，不经过按钮）——函数上的护栏要挡的正是这条路
    const formElement = view.container.querySelector("form");
    expect(formElement).not.toBeNull();
    fireEvent.submit(formElement as HTMLFormElement);
    // 校验是异步的：等一个宏任务，让第二次提交的校验和 onFinish 跑完
    await act(async () => {
      await new Promise((resolve) => {
        setTimeout(resolve, 0);
      });
    });
    expect(acceptInvitation).toHaveBeenCalledTimes(1);

    resolveAccept({
      familyId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60",
      ledgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f",
    });
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });
});
