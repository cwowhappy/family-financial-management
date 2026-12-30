import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { ApiError } from "@/lib/api-client";
import { formatDateTime } from "@/features/account-settings/format-time";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { removeMember } from "../api";
import { aMembership } from "../test-fixtures";
import { MemberList } from "./MemberList";

// 动作成功后的刷新换成替身：看它有没有被调
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ removeMember: vi.fn() }));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderList(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

/** WEB-U09 的两份成员：管理员本人（张三）和成员 李四。 */
function theMemberships() {
  return [
    aMembership(),
    aMembership({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72",
      userId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
      username: "li",
      nickname: "小李",
      profile: {
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73",
        name: "李四",
      },
      role: "MEMBER",
      joinMethod: "INVITED",
      joinedAt: "2026-12-28T02:30:00Z",
    }),
  ];
}

describe("成员列表（WEB-U08、WEB-U14）", () => {
  beforeEach(() => {
    vi.mocked(removeMember).mockReset();
    refresh.mockClear();
  });

  it("行根带 listitem 的语义、以昵称为可访问名（端到端按角色找行，F-004 遗留第 17 条）", () => {
    renderList(<MemberList memberships={theMemberships()} canRemove />);

    expect(screen.getByRole("list")).toBeInTheDocument();
    expect(screen.getAllByRole("listitem")).toHaveLength(
      theMemberships().length,
    );
    expect(
      screen.getByRole("listitem", { name: "爱丽丝" }),
    ).toBeInTheDocument();
  });

  it("每一行是档案的姓名、昵称（用户名）、角色、加入时间；管理员的行没有“移除”，成员的行有", () => {
    renderList(<MemberList memberships={theMemberships()} canRemove />);

    expect(screen.getByText("张三")).toBeInTheDocument();
    expect(screen.getByText("爱丽丝（alice）")).toBeInTheDocument();
    expect(screen.getByText("管理员")).toBeInTheDocument();
    expect(
      screen.getByText(`加入于 ${formatDateTime("2026-12-27T08:00:00Z")}`),
    ).toBeInTheDocument();
    expect(screen.getByText("李四")).toBeInTheDocument();
    expect(screen.getByText("小李（li）")).toBeInTheDocument();
    expect(screen.getByText("成员")).toBeInTheDocument();
    expect(
      screen.getByText(`加入于 ${formatDateTime("2026-12-28T02:30:00Z")}`),
    ).toBeInTheDocument();
    // 只有李四（成员）那一行有“移除”，管理员本人那一行没有
    expect(screen.getAllByRole("button", { name: "移除" })).toHaveLength(1);
  });

  it("看列表的人不是管理员：任何一行都没有“移除”（WEB-U08 的成员视角）", () => {
    renderList(<MemberList memberships={theMemberships()} canRemove={false} />);

    expect(
      screen.queryByRole("button", { name: "移除" }),
    ).not.toBeInTheDocument();
  });

  it("档案为空的成员用昵称顶在姓名的位置", () => {
    renderList(
      <MemberList
        memberships={[
          aMembership({
            profile: null,
            nickname: "无名氏",
            username: "ghost",
          }),
        ]}
        canRemove
      />,
    );

    expect(screen.getByText("无名氏")).toBeInTheDocument();
    expect(screen.getByText("无名氏（ghost）")).toBeInTheDocument();
  });

  it("点“移除”，确认框出现，先取消：不调接口（WEB-U14）", async () => {
    const user = userEvent.setup();
    renderList(<MemberList memberships={theMemberships()} canRemove />);

    await user.click(screen.getByRole("button", { name: "移除" }));
    expect(await screen.findByText("确定移除这个成员吗？")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "取消" }));

    expect(removeMember).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("点“移除”并确认后调移除的接口一次，然后重新取数（WEB-U14）", async () => {
    const user = userEvent.setup();
    vi.mocked(removeMember).mockResolvedValue(undefined);
    renderList(<MemberList memberships={theMemberships()} canRemove />);

    await user.click(screen.getByRole("button", { name: "移除" }));
    await user.click(await screen.findByRole("button", { name: "确认移除" }));

    await waitFor(() => expect(removeMember).toHaveBeenCalledTimes(1));
    expect(removeMember).toHaveBeenCalledWith(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72",
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("移除失败时接口的说明显示在那一行旁边，不刷新", async () => {
    const user = userEvent.setup();
    vi.mocked(removeMember).mockRejectedValue(
      new ApiError("ACC_ADMIN_REQUIRED", "只有管理员能移除成员"),
    );
    renderList(<MemberList memberships={theMemberships()} canRemove />);

    await user.click(screen.getByRole("button", { name: "移除" }));
    await user.click(await screen.findByRole("button", { name: "确认移除" }));

    expect(await screen.findByText("只有管理员能移除成员")).toBeInTheDocument();
    expect(refresh).not.toHaveBeenCalled();
  });
});
