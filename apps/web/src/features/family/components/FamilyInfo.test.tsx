import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { aFamily } from "../test-fixtures";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { updateFamily } from "../api";
import { FamilyInfo } from "./FamilyInfo";

// 编辑表单用 useRouter，也调接口：都换成替身（这里不测编辑表单本身）
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));
vi.mock("../api", () => ({ updateFamily: vi.fn() }));

function renderInfo() {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <FamilyInfo family={aFamily()} />
    </ConfigProvider>,
  );
}

describe("家庭信息（WEB-U08、WEB-U09 的家庭信息块）", () => {
  beforeEach(() => {
    vi.mocked(updateFamily).mockReset();
    refresh.mockClear();
    push.mockClear();
  });

  it("成员看到的家庭信息：头像、名称、“我是成员”、“成员 2 / 10”“档案 3 / 20”，没有“编辑”（WEB-U08）", () => {
    render(
      <ConfigProvider
        wave={{ disabled: true }}
        button={{ autoInsertSpace: false }}
      >
        <FamilyInfo
          family={aFamily({
            myRole: "MEMBER",
            memberCount: 2,
            profileCount: 3,
          })}
        />
      </ConfigProvider>,
    );

    // 头像：接口的缺省键 default 映射的图标（TeamOutlined，可访问名称 team）
    expect(screen.getByRole("img", { name: "team" })).toBeInTheDocument();
    expect(screen.getByText("张家")).toBeInTheDocument();
    expect(screen.getByText("我是成员")).toBeInTheDocument();
    expect(screen.getByText("成员 2 / 10")).toBeInTheDocument();
    expect(screen.getByText("档案 3 / 20")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "编辑" }),
    ).not.toBeInTheDocument();
  });

  it("管理员看到“编辑”（WEB-U09）", () => {
    renderInfo();

    expect(screen.getByText("我是管理员")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "编辑" })).toBeInTheDocument();
  });

  it("点“编辑”显示编辑表单，名称预填现在的家庭名称，取消后回到展示（WEB-U15 的入口）", async () => {
    const user = userEvent.setup();
    renderInfo();

    await user.click(screen.getByRole("button", { name: "编辑" }));

    expect(screen.getByLabelText("家庭名称")).toHaveValue("张家");
    expect(screen.getByRole("button", { name: "保存" })).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "取消" }));
    expect(screen.queryByLabelText("家庭名称")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "编辑" })).toBeInTheDocument();
  });

  it("保存成功后回到展示形态：编辑表单收起，不留在表单上等下一次“取消”（WEB-U15）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateFamily).mockResolvedValue(aFamily());
    renderInfo();

    await user.click(screen.getByRole("button", { name: "编辑" }));
    await user.clear(screen.getByLabelText("家庭名称"));
    await user.type(screen.getByLabelText("家庭名称"), "新名字");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateFamily).toHaveBeenCalledTimes(1));
    // 展示形态回来了：编辑表单不在，再点“编辑”的入口在
    await waitFor(() =>
      expect(screen.getByRole("button", { name: "编辑" })).toBeInTheDocument(),
    );
    expect(screen.queryByLabelText("家庭名称")).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "保存" }),
    ).not.toBeInTheDocument();
  });
});
