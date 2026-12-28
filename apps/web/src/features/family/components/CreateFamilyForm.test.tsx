import type { ReactElement } from "react";
import {
  act,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { ApiError } from "@/lib/api-client";
import type { CreateFamilyRequest } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { createFamily } from "../api";
import { aFamily } from "../test-fixtures";
import { CreateFamilyForm } from "./CreateFamilyForm";

// 路由的跳转换成替身：成功后做了什么，看替身被调了没有
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ createFamily: vi.fn() }));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderForm(ui: ReactElement = <CreateFamilyForm />) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

/** 一个字段输入框下方当前显示的错误。 */
function fieldMessages(label: string): string[] {
  const item = screen.getByLabelText(label).closest(".ant-form-item");
  return Array.from(
    item?.querySelectorAll(".ant-form-item-explain-error") ?? [],
  ).map((node) => node.textContent ?? "");
}

describe("创建家庭的表单（WEB-U03、WEB-U04、WEB-U05、WEB-U07、WEB-U44）", () => {
  beforeEach(() => {
    vi.mocked(createFamily).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("名称留空提交：提示“请输入家庭名称”，没有调接口（WEB-U03）", async () => {
    const user = userEvent.setup();
    renderForm();

    await user.click(screen.getByRole("button", { name: "创建" }));

    expect(await screen.findByText("请输入家庭名称")).toBeInTheDocument();
    expect(createFamily).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("名称只输 1 个字提交：提示“名称至少 2 个字”，没有调接口（WEB-U03）", async () => {
    const user = userEvent.setup();
    renderForm();

    await user.type(screen.getByLabelText("家庭名称"), "张");
    await user.click(screen.getByRole("button", { name: "创建" }));

    expect(await screen.findByText("名称至少 2 个字")).toBeInTheDocument();
    expect(createFamily).not.toHaveBeenCalled();
  });

  it("名称输 21 个字提交：提示“名称最多 20 个字”，没有调接口（WEB-U03）", async () => {
    const user = userEvent.setup();
    renderForm();

    await user.type(
      screen.getByLabelText("家庭名称"),
      "一二三四五六七八九十一二三四五六七八九十1",
    );
    await user.click(screen.getByRole("button", { name: "创建" }));

    expect(await screen.findByText("名称最多 20 个字")).toBeInTheDocument();
    expect(createFamily).not.toHaveBeenCalled();
  });

  it("名称输“ 张家 ”、头像选 home 后提交：调接口一次，正文首尾空白去掉、带头像，成功后刷新页面（WEB-U04）", async () => {
    const user = userEvent.setup();
    vi.mocked(createFamily).mockResolvedValue(aFamily());
    renderForm();

    await user.type(screen.getByLabelText("家庭名称"), " 张家 ");
    await user.click(screen.getByRole("combobox", { name: "头像" }));
    await user.click(await screen.findByRole("option", { name: "home" }));
    await user.click(screen.getByRole("button", { name: "创建" }));

    await waitFor(() => expect(createFamily).toHaveBeenCalledTimes(1));
    const body = vi.mocked(createFamily).mock
      .calls[0]?.[0] as CreateFamilyRequest;
    expect(body.name).toBe("张家");
    expect(body.avatar).toBe("home");
    // 成功后刷新页面（WEB-U04 预期格的最后半句，这条名下自己锁）
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    expect(push).not.toHaveBeenCalled();
  });

  it("不选头像提交：正文里没有 avatar 字段（WEB-U05）", async () => {
    const user = userEvent.setup();
    vi.mocked(createFamily).mockResolvedValue(aFamily());
    renderForm();

    await user.type(screen.getByLabelText("家庭名称"), "张家");
    await user.click(screen.getByRole("button", { name: "创建" }));

    await waitFor(() => expect(createFamily).toHaveBeenCalledTimes(1));
    const body = vi.mocked(createFamily).mock
      .calls[0]?.[0] as CreateFamilyRequest;
    expect(body.name).toBe("张家");
    expect(body.avatar).toBeUndefined();
    expect("avatar" in body).toBe(false);
  });

  it("已属于家庭时（ACC_ALREADY_IN_FAMILY）：接口的说明显示在表单上方，并刷新页面（WEB-U05）", async () => {
    const user = userEvent.setup();
    vi.mocked(createFamily).mockRejectedValue(
      new ApiError("ACC_ALREADY_IN_FAMILY", "你已经在一个家庭里了"),
    );
    renderForm();

    await user.type(screen.getByLabelText("家庭名称"), "张家");
    await user.click(screen.getByRole("button", { name: "创建" }));

    const message = await screen.findByText("你已经在一个家庭里了");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(fieldMessages("家庭名称")).toEqual([]);
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(push).not.toHaveBeenCalled();
  });

  it("头像的选项来自内置的图标集，不包含系统默认头像；选中之后表单里显示它（WEB-U07）", async () => {
    const user = userEvent.setup();
    renderForm();

    await user.click(screen.getByRole("combobox", { name: "头像" }));
    const options = await screen.findAllByRole("option");
    expect(options.length).toBeGreaterThanOrEqual(7);
    // default 不在选项里（它的图标是 TeamOutlined，可访问名称 team）
    expect(
      screen.queryByRole("option", { name: "team" }),
    ).not.toBeInTheDocument();
    // 能从内置的图标集里选一个
    await user.click(await screen.findByRole("option", { name: "home" }));
    await waitFor(() => {
      const icons = screen.getAllByRole("img", { name: "home" });
      expect(icons.some((icon) => icon.closest(".ant-select") !== null)).toBe(
        true,
      );
    });
  });

  it("提交中再触发一次提交事件（回车会派发的 submit 事件，这里直接注入）：接口只被调一次，成功后照旧刷新页面（WEB-U44）", async () => {
    const user = userEvent.setup();
    let resolveSubmit!: (
      value: Awaited<ReturnType<typeof createFamily>>,
    ) => void;
    vi.mocked(createFamily).mockImplementation(
      () =>
        new Promise<Awaited<ReturnType<typeof createFamily>>>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const view = renderForm();

    await user.type(screen.getByLabelText("家庭名称"), "张家");
    // 在输入框里按回车提交（隐式提交会去点默认的提交按钮）
    await user.type(screen.getByLabelText("家庭名称"), "{enter}");
    await waitFor(() => expect(createFamily).toHaveBeenCalledTimes(1));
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
    expect(createFamily).toHaveBeenCalledTimes(1);

    resolveSubmit(aFamily());
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    expect(push).not.toHaveBeenCalled();
  });
});
