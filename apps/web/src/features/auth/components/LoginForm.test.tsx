import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { UserResponse } from "@/lib/api/types.gen";
import { login } from "../api";
import { LoginForm } from "./LoginForm";

// 路由的跳转换成替身：表单成功后去了哪里，看替身收到了什么地址
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ login: vi.fn() }));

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

/** 造一个登录成功后接口返回的用户，按用例的需要改字段。 */
function aUser(overrides: Partial<UserResponse> = {}): UserResponse {
  return {
    id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d",
    username: "alice",
    nickname: "爱丽丝",
    mustChangePassword: false,
    createdAt: "2026-12-27T08:00:00Z",
    phone: null,
    phoneBoundAt: null,
    wechatBound: false,
    ...overrides,
  };
}

/** 填上用户名和密码并点登录。 */
async function fillAndSubmit(username: string, password: string) {
  const user = userEvent.setup();
  await user.type(screen.getByLabelText("用户名"), username);
  await user.type(screen.getByLabelText("密码"), password);
  await user.click(screen.getByRole("button", { name: "登录" }));
}

describe("登录表单（WEB-U01、WEB-U02、WEB-U03）", () => {
  beforeEach(() => {
    vi.mocked(login).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  it("用户名和密码都空着提交，两个输入框下各有一句提示，没有发请求（WEB-U01）", async () => {
    renderForm(<LoginForm next="/settings/account" />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "登录" }));

    expect(await screen.findByText("请输入用户名")).toBeInTheDocument();
    expect(screen.getByText("请输入密码")).toBeInTheDocument();
    expect(login).not.toHaveBeenCalled();
  });

  it("接口返回 ACC_INVALID_CREDENTIALS 时表单上方显示说明，按钮恢复可用，可以重新提交（WEB-U02）", async () => {
    vi.mocked(login).mockRejectedValue(
      new ApiError("ACC_INVALID_CREDENTIALS", "用户名或密码错误"),
    );
    renderForm(<LoginForm next="/" />);
    await fillAndSubmit("alice", "wrong-password");

    const message = await screen.findByText("用户名或密码错误");
    expect(message).toBeInTheDocument();
    // 说明显示在表单上方的提示条里，不在输入框下
    expect(message.closest(".ant-alert")).toBeInTheDocument();
    const button = screen.getByRole("button", { name: "登录" });
    expect(button).toBeEnabled();

    await userEvent.setup().click(button);
    await waitFor(() => expect(login).toHaveBeenCalledTimes(2));
  });

  it("登录成功后跳到 next 指的站内路径并刷新登录态（WEB-U03）", async () => {
    vi.mocked(login).mockResolvedValue(aUser());
    renderForm(<LoginForm next="/settings/account" />);
    await fillAndSubmit("alice", "correct-horse-battery");

    await waitFor(() => expect(replace).toHaveBeenCalledTimes(1));
    expect(replace).toHaveBeenCalledWith("/settings/account");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("必须先改密码的用户登录后直接去改密码页，带上要回的页面（E2E-05）", async () => {
    vi.mocked(login).mockResolvedValue(aUser({ mustChangePassword: true }));
    renderForm(<LoginForm next="/settings/account" />);
    await fillAndSubmit("alice", "correct-horse-battery");

    await waitFor(() => expect(replace).toHaveBeenCalledTimes(1));
    expect(replace).toHaveBeenCalledWith(
      "/change-password?next=%2Fsettings%2Faccount",
    );
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("必须先改密码的用户登录时没带 next，去改密码页并让改完回到首页（E2E-05）", async () => {
    vi.mocked(login).mockResolvedValue(aUser({ mustChangePassword: true }));
    renderForm(<LoginForm next="" />);
    await fillAndSubmit("alice", "correct-horse-battery");

    await waitFor(() => expect(replace).toHaveBeenCalledTimes(1));
    expect(replace).toHaveBeenCalledWith("/change-password?next=%2F");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it.each(["https://evil.example", "//evil.example"])(
    "next 是 %s 时不跳到外站，回到首页（WEB-U03）",
    async (next) => {
      vi.mocked(login).mockResolvedValue(aUser());
      renderForm(<LoginForm next={next} />);
      await fillAndSubmit("alice", "correct-horse-battery");

      await waitFor(() => expect(replace).toHaveBeenCalledTimes(1));
      expect(replace).toHaveBeenCalledWith("/");
      expect(refresh).toHaveBeenCalledTimes(1);
    },
  );

  it("字段级的错误里没有对应输入框的，显示在表单上方（设计 4.4）", async () => {
    vi.mocked(login).mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "提交的内容有不符合要求的地方", {
        details: [
          {
            field: "inviteCode",
            code: "PATTERN",
            message: "登录表单上没有这个输入框",
          },
        ],
      }),
    );
    renderForm(<LoginForm next="/" />);
    await fillAndSubmit("alice", "correct-horse-battery");

    const message = await screen.findByText("登录表单上没有这个输入框");
    expect(message.closest(".ant-alert")).toBeInTheDocument();
  });

  it("“注册”的链接带着同一个 next（F-004 WEB-U29：没注册的被邀请人先去注册，再回到加入页）", () => {
    renderForm(<LoginForm next="/join?code=ABCDEFGH" />);

    expect(screen.getByRole("link", { name: "注册" })).toHaveAttribute(
      "href",
      "/register?next=%2Fjoin%3Fcode%3DABCDEFGH",
    );
  });

  it("没带 next 时“注册”的链接就是普通的注册页（F-004 WEB-U29）", () => {
    renderForm(<LoginForm next="" />);

    expect(screen.getByRole("link", { name: "注册" })).toHaveAttribute(
      "href",
      "/register",
    );
  });
});
