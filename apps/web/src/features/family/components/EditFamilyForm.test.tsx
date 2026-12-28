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
import type { UpdateFamilyRequest } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { aFamily } from "../test-fixtures";
import { updateFamily } from "../api";
import { EditFamilyForm } from "./EditFamilyForm";

// 路由的跳转换成替身：成功后做了什么，看替身被调了没有
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ updateFamily: vi.fn() }));

// 保存和取消的回调换成替身：父组件靠它们收起表单
const onCancel = vi.hoisted(() => vi.fn());
const onSaved = vi.hoisted(() => vi.fn());

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderForm(
  ui: ReactElement = (
    <EditFamilyForm family={aFamily()} onCancel={onCancel} onSaved={onSaved} />
  ),
) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

describe("编辑家庭信息的表单（WEB-U15、WEB-U44）", () => {
  beforeEach(() => {
    vi.mocked(updateFamily).mockReset();
    push.mockClear();
    refresh.mockClear();
    onCancel.mockClear();
    onSaved.mockClear();
  });

  it("名称留空保存：提示“请输入家庭名称”，没有调接口（WEB-U15）", async () => {
    const user = userEvent.setup();
    renderForm();

    await user.clear(screen.getByLabelText("家庭名称"));
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("请输入家庭名称")).toBeInTheDocument();
    expect(updateFamily).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
    expect(onSaved).not.toHaveBeenCalled();
  });

  it("名称改成“ 新名字 ”保存：调接口一次，正文带着去掉空白的新名称和原来的头像，成功后重新取数并通知父组件收起（WEB-U15）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateFamily).mockResolvedValue(aFamily());
    // WEB-U15 的“avatar: 原来的头像”要有原来的头像可选：用选过头像（home）的家庭做前置
    renderForm(
      <EditFamilyForm
        family={aFamily({ avatar: "home" })}
        onCancel={onCancel}
        onSaved={onSaved}
      />,
    );

    await user.clear(screen.getByLabelText("家庭名称"));
    await user.type(screen.getByLabelText("家庭名称"), " 新名字 ");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateFamily).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateFamily).mock
      .calls[0]?.[0] as UpdateFamilyRequest;
    expect(body.name).toBe("新名字");
    // 没有动头像，正文里沿用原来的头像
    expect(body.avatar).toBe("home");
    // 成功后重新取数（WEB-U15 预期格的最后半句，这条名下自己锁）
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    expect(onSaved).toHaveBeenCalledTimes(1);
    expect(push).not.toHaveBeenCalled();
  });

  it("头像没有选过（default）的家庭：下拉不预选、不显示原始键名，保存正文不带 avatar（服务端落回缺省）", async () => {
    const user = userEvent.setup();
    vi.mocked(updateFamily).mockResolvedValue(aFamily());
    renderForm();

    // 夹具的缺省键是 default：不在选项里（设计 4.2），下拉里显示不出它的原始文本
    expect(screen.queryByText("default")).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateFamily).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateFamily).mock
      .calls[0]?.[0] as UpdateFamilyRequest;
    expect("avatar" in body).toBe(false);
  });

  it("头像可以一起换：选了别的图标后正文里带新的键", async () => {
    const user = userEvent.setup();
    vi.mocked(updateFamily).mockResolvedValue(aFamily());
    renderForm();

    await user.click(screen.getByRole("combobox", { name: "头像" }));
    await user.click(await screen.findByRole("option", { name: "home" }));
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(updateFamily).toHaveBeenCalledTimes(1));
    const body = vi.mocked(updateFamily).mock
      .calls[0]?.[0] as UpdateFamilyRequest;
    expect(body.avatar).toBe("home");
  });

  it("接口失败时说明落在表单上方，不跳转", async () => {
    const user = userEvent.setup();
    vi.mocked(updateFamily).mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "名称最多 20 个字"),
    );
    renderForm();

    await user.clear(screen.getByLabelText("家庭名称"));
    await user.type(screen.getByLabelText("家庭名称"), "新名字");
    await user.click(screen.getByRole("button", { name: "保存" }));

    expect(await screen.findByText("名称最多 20 个字")).toBeInTheDocument();
    expect(push).not.toHaveBeenCalled();
  });

  it("提交中再触发一次提交事件（回车会派发的 submit 事件，这里直接注入）：接口只被调一次，成功后照旧重新取数（WEB-U44）", async () => {
    const user = userEvent.setup();
    let resolveSubmit!: (
      value: Awaited<ReturnType<typeof updateFamily>>,
    ) => void;
    vi.mocked(updateFamily).mockImplementation(
      () =>
        new Promise<Awaited<ReturnType<typeof updateFamily>>>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const view = renderForm();

    await user.clear(screen.getByLabelText("家庭名称"));
    await user.type(screen.getByLabelText("家庭名称"), "新名字");
    // 在输入框里按回车提交（隐式提交会去点默认的提交按钮）
    await user.type(screen.getByLabelText("家庭名称"), "{enter}");
    await waitFor(() => expect(updateFamily).toHaveBeenCalledTimes(1));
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
    expect(updateFamily).toHaveBeenCalledTimes(1);

    resolveSubmit(aFamily());
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    expect(onSaved).toHaveBeenCalledTimes(1);
  });
});
