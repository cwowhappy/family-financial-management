import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent, { type UserEvent } from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import { register } from "../api";
import { RegisterForm } from "./RegisterForm";

// 路由的跳转换成替身：注册成功后去了哪里，看替身收到了什么地址
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ register: vi.fn() }));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderForm(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

/** 造一个注册成功后接口返回的用户。 */
function aUser(): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
    phone: null,
    phoneBoundAt: null,
    wechatBound: false,
  };
}

/** 按规格填一份合法的注册内容。 */
async function fillValidForm(user: UserEvent) {
  await user.type(screen.getByLabelText("注册邀请码"), "local-dev-invite-code");
  await user.type(screen.getByLabelText("用户名"), "alice");
  await user.type(screen.getByLabelText("密码"), "correct-horse-battery");
  await user.type(screen.getByLabelText("确认密码"), "correct-horse-battery");
}

/** 填好合法内容并点注册。 */
async function fillAndSubmit() {
  const user = userEvent.setup();
  await fillValidForm(user);
  await user.click(screen.getByRole("button", { name: "注册" }));
  return user;
}

describe("注册表单（WEB-U04 到 WEB-U07）", () => {
  beforeEach(() => {
    vi.mocked(register).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  it("提交期间按钮禁用，连点两次也只发一个请求（WEB-U04）", async () => {
    let resolveRegister!: (value: UserResponse) => void;
    vi.mocked(register).mockImplementation(
      () =>
        new Promise<UserResponse>((resolve) => {
          resolveRegister = resolve;
        }),
    );
    renderForm(<RegisterForm />);
    const user = userEvent.setup();
    await fillValidForm(user);
    const button = screen.getByRole("button", { name: "注册" });
    await user.click(button);
    expect(register).toHaveBeenCalledTimes(1);
    expect(button).toBeDisabled();

    // 接口没返回之前再点，不会发出第二个请求
    await user.click(button);
    expect(register).toHaveBeenCalledTimes(1);

    resolveRegister(aUser());
    await waitFor(() => expect(replace).toHaveBeenCalledWith("/"));
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("字段级的错误显示在对应的输入框下（WEB-U05）", async () => {
    vi.mocked(register).mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "提交的内容有不符合要求的地方", {
        details: [
          {
            field: "username",
            code: "SIZE",
            message: "用户名要 3 到 32 个字符",
          },
          { field: "nickname", code: "SIZE", message: "昵称最多 20 个字符" },
        ],
      }),
    );
    renderForm(<RegisterForm />);
    await fillAndSubmit();

    const usernameError = await screen.findByText("用户名要 3 到 32 个字符");
    expect(usernameError.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("用户名"),
    );
    const nicknameError = screen.getByText("昵称最多 20 个字符");
    expect(nicknameError.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("昵称（选填）"),
    );
  });

  it("ACC_USERNAME_TAKEN 这类没有明细的说明显示在表单上方（WEB-U06）", async () => {
    vi.mocked(register).mockRejectedValue(
      new ApiError("ACC_USERNAME_TAKEN", "这个用户名已经被使用了"),
    );
    renderForm(<RegisterForm />);
    await fillAndSubmit();

    const message = await screen.findByText("这个用户名已经被使用了");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "注册" })).toBeEnabled();
  });

  it("两次密码不一致就提示在确认密码的输入框下，不发请求（WEB-U07）", async () => {
    renderForm(<RegisterForm />);
    const user = userEvent.setup();
    await user.type(
      screen.getByLabelText("注册邀请码"),
      "local-dev-invite-code",
    );
    await user.type(screen.getByLabelText("用户名"), "alice");
    await user.type(screen.getByLabelText("密码"), "correct-horse-battery");
    await user.type(screen.getByLabelText("确认密码"), "different-horse");
    await user.click(screen.getByRole("button", { name: "注册" }));

    const mismatchError = await screen.findByText("两次输入的密码不一致");
    // 提示落在确认密码的输入框所在的表单项里，不是表单上方的说明
    expect(mismatchError.closest(".ant-form-item")).toContainElement(
      screen.getByText("确认密码"),
    );
    expect(mismatchError.closest(".ant-alert")).not.toBeInTheDocument();
    expect(register).not.toHaveBeenCalled();
    expect(replace).not.toHaveBeenCalled();
  });

  it("明细里对得上输入框的落在输入框下，对不上的显示在表单上方（设计 4.4）", async () => {
    vi.mocked(register).mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "提交的内容有不符合要求的地方", {
        details: [
          {
            field: "username",
            code: "SIZE",
            message: "用户名要 3 到 32 个字符",
          },
          {
            // 注册表单上没有邮箱的输入框，这条明细对不上任何输入框
            field: "email",
            code: "PATTERN",
            message: "邮箱里有不允许的字符",
          },
        ],
      }),
    );
    renderForm(<RegisterForm />);
    await fillAndSubmit();

    // 对得上的落到对应的输入框下
    const usernameError = await screen.findByText("用户名要 3 到 32 个字符");
    expect(usernameError.closest(".ant-form-item")).toContainElement(
      screen.getByLabelText("用户名"),
    );
    // 对不上的显示在表单上方，接口的整体说明不重复出现
    const unmatchedError = screen.getByText("邮箱里有不允许的字符");
    expect(unmatchedError.closest(".ant-alert")).toBeInTheDocument();
    expect(
      screen.queryByText("提交的内容有不符合要求的地方"),
    ).not.toBeInTheDocument();
  });

  it("用户名不符合规则时提示，不发请求", async () => {
    renderForm(<RegisterForm />);
    const user = userEvent.setup();
    await user.type(
      screen.getByLabelText("注册邀请码"),
      "local-dev-invite-code",
    );
    await user.type(screen.getByLabelText("用户名"), "1alice");
    await user.type(screen.getByLabelText("密码"), "correct-horse-battery");
    await user.type(screen.getByLabelText("确认密码"), "correct-horse-battery");
    await user.click(screen.getByRole("button", { name: "注册" }));

    expect(
      await screen.findByText(
        "用户名要以字母开头，3 到 32 个字符，只能包含字母、数字和下划线",
      ),
    ).toBeInTheDocument();
    expect(register).not.toHaveBeenCalled();
  });

  it("密码少于 8 个字符时提示，不发请求", async () => {
    renderForm(<RegisterForm />);
    const user = userEvent.setup();
    await user.type(
      screen.getByLabelText("注册邀请码"),
      "local-dev-invite-code",
    );
    await user.type(screen.getByLabelText("用户名"), "alice");
    await user.type(screen.getByLabelText("密码"), "short");
    await user.type(screen.getByLabelText("确认密码"), "short");
    await user.click(screen.getByRole("button", { name: "注册" }));

    expect(
      await screen.findByText("密码要 8 到 64 个字符"),
    ).toBeInTheDocument();
    expect(register).not.toHaveBeenCalled();
  });

  it("注册成功后进入首页（设计 4.3）", async () => {
    vi.mocked(register).mockResolvedValue(aUser());
    renderForm(<RegisterForm />);
    await fillAndSubmit();

    await waitFor(() => expect(replace).toHaveBeenCalledTimes(1));
    expect(replace).toHaveBeenCalledWith("/");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("注册成功后回 next 指的站内页面（F-004 WEB-U29：没注册的被邀请人回到加入页）", async () => {
    vi.mocked(register).mockResolvedValue(aUser());
    renderForm(<RegisterForm next="/join?code=ABCDEFGH" />);
    await fillAndSubmit();

    await waitFor(() => expect(replace).toHaveBeenCalledTimes(1));
    expect(replace).toHaveBeenCalledWith("/join?code=ABCDEFGH");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it.each(["https://evil.example/join", "//evil.example/join"])(
    "next 是 %s 时表单自己再兜一道，回到首页（F-004 WEB-U29）",
    async (next) => {
      vi.mocked(register).mockResolvedValue(aUser());
      renderForm(<RegisterForm next={next} />);
      await fillAndSubmit();

      await waitFor(() => expect(replace).toHaveBeenCalledTimes(1));
      expect(replace).toHaveBeenCalledWith("/");
      expect(refresh).toHaveBeenCalledTimes(1);
    },
  );
});
