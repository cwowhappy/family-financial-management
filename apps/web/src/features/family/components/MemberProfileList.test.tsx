import type { ReactElement } from "react";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { ApiError } from "@/lib/api-client";
import { beforeEach, describe, expect, it, vi } from "vitest";
import {
  archiveMemberProfile,
  deleteMemberProfile,
  unarchiveMemberProfile,
  updateMemberProfile,
} from "../api";
import { aMemberProfile } from "../test-fixtures";
import { MemberProfileList } from "./MemberProfileList";

// 动作成功后的刷新换成替身：看它有没有被调
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({
  archiveMemberProfile: vi.fn(),
  unarchiveMemberProfile: vi.fn(),
  deleteMemberProfile: vi.fn(),
  updateMemberProfile: vi.fn(),
}));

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

/** WEB-U21 的三份档案：小张（没有绑定）、李四（绑定中）、老张（已归档）。 */
function theProfiles() {
  return [
    aMemberProfile({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
      name: "小张",
      relationship: "CHILD",
      birthDate: "2018-05-06",
    }),
    aMemberProfile({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73",
      name: "李四",
      relationship: "SPOUSE",
      member: {
        userId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
        nickname: "小李",
        username: "li",
      },
    }),
    aMemberProfile({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75",
      name: "老张",
      relationship: "PARENT",
      status: "ARCHIVED",
    }),
  ];
}

describe("成员档案列表（WEB-U21、WEB-U22）", () => {
  beforeEach(() => {
    vi.mocked(archiveMemberProfile).mockReset();
    vi.mocked(unarchiveMemberProfile).mockReset();
    vi.mocked(deleteMemberProfile).mockReset();
    vi.mocked(updateMemberProfile).mockReset();
    refresh.mockClear();
  });

  it("正常的每一行是姓名、与本人关系、出生日期、绑定的成员（昵称）、状态，行上有“编辑”“归档”“删除”；已归档的折成一栏；上方有“新增档案”", async () => {
    const user = userEvent.setup();
    renderList(<MemberProfileList profiles={theProfiles()} />);

    expect(
      screen.getByRole("button", { name: "新增档案" }),
    ).toBeInTheDocument();
    expect(screen.getByText("小张")).toBeInTheDocument();
    expect(screen.getByText("子女")).toBeInTheDocument();
    expect(screen.getByText("2018-05-06")).toBeInTheDocument();
    expect(screen.getByText("小李")).toBeInTheDocument();
    expect(screen.getByText("未绑定")).toBeInTheDocument();
    // 正常的行：编辑、归档、删除（老张在折叠的一栏里，还没有渲染）
    expect(screen.getAllByRole("button", { name: "编辑" })).toHaveLength(2);
    expect(screen.getAllByRole("button", { name: "归档" })).toHaveLength(2);
    expect(screen.getAllByRole("button", { name: "删除" })).toHaveLength(2);
    // 已归档的折成一栏
    expect(screen.queryByText("老张")).not.toBeInTheDocument();
    await user.click(screen.getByText(/已归档（1）/));
    expect(await screen.findByText("老张")).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "取消归档" })).toHaveLength(1);
  });

  it("点 小张 的“归档”：调归档的接口一次，然后重新取数（WEB-U21）", async () => {
    const user = userEvent.setup();
    vi.mocked(archiveMemberProfile).mockResolvedValue(aMemberProfile());
    renderList(<MemberProfileList profiles={theProfiles()} />);

    // 正常的列表里 小张 在前，它的归档按钮是第一个
    await user.click(screen.getAllByRole("button", { name: "归档" })[0]);

    await waitFor(() => expect(archiveMemberProfile).toHaveBeenCalledTimes(1));
    expect(archiveMemberProfile).toHaveBeenCalledWith(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    expect(deleteMemberProfile).not.toHaveBeenCalled();
  });

  it("点 小张 的“删除”，先取消：不调接口；再点并确认：调删除的接口一次（WEB-U21）", async () => {
    const user = userEvent.setup();
    vi.mocked(deleteMemberProfile).mockResolvedValue(undefined);
    renderList(<MemberProfileList profiles={theProfiles()} />);

    await user.click(screen.getAllByRole("button", { name: "删除" })[0]);
    expect(await screen.findByText("确定删除这个档案吗？")).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "取消" }));
    expect(deleteMemberProfile).not.toHaveBeenCalled();

    await user.click(screen.getAllByRole("button", { name: "删除" })[0]);
    await user.click(await screen.findByRole("button", { name: "确认删除" }));

    await waitFor(() => expect(deleteMemberProfile).toHaveBeenCalledTimes(1));
    expect(deleteMemberProfile).toHaveBeenCalledWith(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("点 李四 的“归档”（绑定中，接口返回 ACC_PROFILE_IN_USE）：说明显示在 李四 这一行旁边，列表没有变（WEB-U21）", async () => {
    const user = userEvent.setup();
    vi.mocked(archiveMemberProfile).mockRejectedValue(
      new ApiError("ACC_PROFILE_IN_USE", "这个档案已绑定成员，先解绑再归档"),
    );
    renderList(<MemberProfileList profiles={theProfiles()} />);

    // 正常的列表里 小张 在前、李四 在后，李四 的归档按钮是第二个
    await user.click(screen.getAllByRole("button", { name: "归档" })[1]);

    const message = await screen.findByText("这个档案已绑定成员，先解绑再归档");
    // 接口的说明显示在这一行的动作旁边：它和这一行的“编辑”在同一个动作区里
    const actionsArea = message.closest(".ant-flex");
    expect(actionsArea).toBeInTheDocument();
    expect(
      within(actionsArea as HTMLElement).getByRole("button", {
        name: "编辑",
      }),
    ).toBeInTheDocument();
    expect(refresh).not.toHaveBeenCalled();
    // 列表没有变：小张 的行还在，两行的“归档”也都在（失败的按钮刚从 loading
    // 退出来，antd 的动画图标在 jsdom 里还挂着，可访问名称多了“loading”，
    // 折叠一栏的“已归档（1）”按钮不在此列）
    expect(screen.getByText("小张")).toBeInTheDocument();
    expect(
      screen.getAllByRole("button", { name: /^(loading )?归档$/ }),
    ).toHaveLength(2);
  });

  it("展开已归档一栏，点 老张 的“取消归档”：调取消归档的接口一次，然后重新取数（WEB-U22）", async () => {
    const user = userEvent.setup();
    vi.mocked(unarchiveMemberProfile).mockResolvedValue(aMemberProfile());
    renderList(<MemberProfileList profiles={theProfiles()} />);

    await user.click(screen.getByText(/已归档（1）/));
    await user.click(await screen.findByRole("button", { name: "取消归档" }));

    await waitFor(() =>
      expect(unarchiveMemberProfile).toHaveBeenCalledTimes(1),
    );
    expect(unarchiveMemberProfile).toHaveBeenCalledWith(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75",
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("已归档的也能编辑：点 老张 的“编辑”，改姓名保存，调修改的接口一次（WEB-U22）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateMemberProfile).mockResolvedValue(aMemberProfile());
    renderList(<MemberProfileList profiles={theProfiles()} />);

    await user.click(screen.getByText(/已归档（1）/));
    // 展开后有三个“编辑”（小张、李四、老张），老张 的是最后一个
    await user.click(
      (await screen.findAllByRole("button", { name: "编辑" }))[2],
    );

    const nameInput = await screen.findByLabelText("姓名");
    expect(nameInput).toHaveValue("老张");
    await user.clear(nameInput);
    await user.type(nameInput, "老爷子");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateMemberProfile).toHaveBeenCalledTimes(1));
    expect(updateMemberProfile).toHaveBeenCalledWith(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75",
      expect.objectContaining({ name: "老爷子" }),
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("表单开着时行上的归档、取消归档、删除都禁用；行上的编辑不受影响，收起表单后恢复（F-004 遗留第 6 条）", async () => {
    const user = userEvent.setup();
    renderList(<MemberProfileList profiles={theProfiles()} />);

    // 新增的表单开着：正常的行上“归档”“删除”禁用；已归档一栏展开后
    // “取消归档”也禁用；“编辑”和“新增档案”的入口不在条目里，不动
    await user.click(screen.getByRole("button", { name: "新增档案" }));
    // 两行正常的档案各有一个“归档”
    expect(
      screen.getAllByRole("button", { name: "归档", exact: true }),
    ).toHaveLength(2);
    for (const button of screen.getAllByRole("button", {
      name: "归档",
      exact: true,
    })) {
      expect(button).toBeDisabled();
    }
    // 正常的两行各有一个“删除”（已归档一栏折着，里面的还没渲染）
    expect(screen.getAllByRole("button", { name: "删除" })).toHaveLength(2);
    for (const button of screen.getAllByRole("button", { name: "删除" })) {
      expect(button).toBeDisabled();
    }
    await user.click(screen.getByText(/已归档（1）/));
    expect(
      await screen.findByRole("button", { name: "取消归档" }),
    ).toBeDisabled();
    for (const button of screen.getAllByRole("button", { name: "编辑" })) {
      expect(button).toBeEnabled();
    }

    // 收起表单后行上的动作恢复
    await user.click(screen.getByRole("button", { name: "取消" }));
    for (const button of screen.getAllByRole("button", {
      name: "归档",
      exact: true,
    })) {
      expect(button).toBeEnabled();
    }
    for (const button of screen.getAllByRole("button", { name: "删除" })) {
      expect(button).toBeEnabled();
    }
  });

  it("正在编辑 小张 时点 李四 行的“编辑”：表单整个换成 李四 的数据，保存的是 李四（评审重要 1：换编辑目标要重挂载）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateMemberProfile).mockResolvedValue(aMemberProfile());
    renderList(<MemberProfileList profiles={theProfiles()} />);

    // 正常的列表里 小张 在前、李四 在后
    await user.click(screen.getAllByRole("button", { name: "编辑" })[0]);
    expect(screen.getByLabelText("姓名")).toHaveValue("小张");
    // 不收起表单、直接换编辑目标
    await user.click(screen.getAllByRole("button", { name: "编辑" })[1]);

    // 表单里是 李四 的姓名和空的出生日期，不是留在表单里的小张
    expect(screen.getByLabelText("姓名")).toHaveValue("李四");
    expect(screen.getByLabelText("出生日期")).toHaveValue("");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateMemberProfile).toHaveBeenCalledTimes(1));
    // 整体替换写的是 李四 自己的数据；不是 小张 的值写进 李四 的档案
    expect(updateMemberProfile).toHaveBeenCalledWith(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73",
      { name: "李四", relationship: "SPOUSE" },
    );
    const body = vi.mocked(updateMemberProfile).mock.calls[0]?.[1];
    expect("birthDate" in (body ?? {})).toBe(false);
  });

  it("点“新增档案”填了一半再点 小张 行的“编辑”：表单换成 小张 的数据，不是新增的半成品（评审重要 1）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateMemberProfile).mockResolvedValue(aMemberProfile());
    renderList(<MemberProfileList profiles={theProfiles()} />);

    await user.click(screen.getByRole("button", { name: "新增档案" }));
    await user.type(screen.getByLabelText("姓名"), "小新");
    // 新增的表单开着，直接点 小张 行的“编辑”
    await user.click(screen.getAllByRole("button", { name: "编辑" })[0]);

    // 表单里是 小张 的姓名，不是半填的“小新”
    expect(screen.getByLabelText("姓名")).toHaveValue("小张");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateMemberProfile).toHaveBeenCalledTimes(1));
    expect(updateMemberProfile).toHaveBeenCalledWith(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
      { name: "小张", relationship: "CHILD", birthDate: "2018-05-06" },
    );
  });
});
