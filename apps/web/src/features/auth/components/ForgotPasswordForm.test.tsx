import { act, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import type { ReactElement } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import { ForgotPasswordForm } from "./ForgotPasswordForm";

// 路由的跳转换成替身：找回成功后不自动登录也不跳转，用例断言它们没有被调到
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）；
// login、register、logout 留着给“不自动登录、不调其它接口”的断言用
const login = vi.hoisted(() => vi.fn());
const register = vi.hoisted(() => vi.fn());
const logout = vi.hoisted(() => vi.fn());
const sendPasswordResetCode = vi.hoisted(() => vi.fn());
const resetPassword = vi.hoisted(() => vi.fn());

vi.mock("../api", () => ({
  login,
  register,
  logout,
  sendPasswordResetCode,
  resetPassword,
}));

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

/** 发码替身的成功响应：已绑定手机号的掩码（用例表 WEB-U75 的样本）。 */
const MASKED_PHONE = "139****0001";

/** 第一步：填用户名并提交，等到第二步的掩码行出现。 */
async function submitUsernameAndReachReset(
  user: ReturnType<typeof userEvent.setup>,
) {
  await user.type(screen.getByLabelText("用户名"), "alice");
  await user.click(screen.getByRole("button", { name: "提交" }));
  await vi.waitFor(() => {
    expect(
      screen.getByText(`验证码将发送到 ${MASKED_PHONE}`),
    ).toBeInTheDocument();
  });
}

/** 第二步：填验证码和两处新密码（确认密码照注册表单只在前端比对）。 */
async function fillResetForm(
  user: ReturnType<typeof userEvent.setup>,
  code: string,
  password: string,
) {
  await user.type(screen.getByLabelText("验证码"), code);
  await user.type(screen.getByLabelText("新密码"), password);
  await user.type(screen.getByLabelText("确认密码"), password);
}

describe("忘记密码表单的三步（WEB-U75、WEB-U76、WEB-U77）", () => {
  beforeEach(() => {
    // 只伪造定时器这几样（倒计时要用），Date、微任务这些留给真的：
    // React 的调度器和 RTL 的渲染都靠它们，全伪造会让渲染停摆。
    // shouldAdvanceTime 让被伪造的 0ms 定时器随真实时间走：RTL 的
    // asyncWrapper 排一个 0ms 的定时器排空微任务，vitest 没有 jest 的
    // 全局替身给它拨钟，不放开这一项渲染会永远等下去
    vi.useFakeTimers({
      toFake: ["setTimeout", "clearTimeout", "setInterval", "clearInterval"],
      shouldAdvanceTime: true,
    });
    login.mockReset();
    register.mockReset();
    logout.mockReset();
    sendPasswordResetCode.mockReset();
    resetPassword.mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("已绑定手机号的用户名提交后显示掩码与倒计时，出现验证码和新密码（WEB-U75）", async () => {
    sendPasswordResetCode.mockResolvedValue({
      phoneMasked: MASKED_PHONE,
    });
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await user.type(screen.getByLabelText("用户名"), "alice");
    await user.click(screen.getByRole("button", { name: "提交" }));

    // 发码只调一次，正文只有用户名
    await vi.waitFor(() =>
      expect(sendPasswordResetCode).toHaveBeenCalledTimes(1),
    );
    expect(sendPasswordResetCode).toHaveBeenCalledWith({ username: "alice" });
    // 掩码来自接口，文案里拼
    await vi.waitFor(() => {
      expect(
        screen.getByText(`验证码将发送到 ${MASKED_PHONE}`),
      ).toBeInTheDocument();
    });
    // 第一条已在第一步发出，按钮一进第二步就在 60 秒倒计时里（设计 4.3）
    await vi.waitFor(() => {
      expect(
        screen.getByRole("button", { name: /秒后可重新发送/ }),
      ).toBeDisabled();
    });
    expect(screen.getByLabelText("验证码")).toBeInTheDocument();
    expect(screen.getByLabelText("新密码")).toBeInTheDocument();
    expect(screen.getByLabelText("确认密码")).toBeInTheDocument();
  });

  it("没绑定手机号和用户名不存在都显示联系产品负责人，没有第二步（WEB-U75）", async () => {
    // 用户名不存在和没绑定是同一个响应形状（phoneMasked 为空，设计 1.5），
    // 替身对两个用户名都返回 null，页面不区分
    sendPasswordResetCode.mockResolvedValue({ phoneMasked: null });
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await user.type(screen.getByLabelText("用户名"), "alice");
    await user.click(screen.getByRole("button", { name: "提交" }));

    const hint = await vi.waitFor(() =>
      screen.getByText("这个账号没有绑定手机号，请联系产品负责人重置"),
    );
    expect(hint.closest(".ant-alert")).toBeInTheDocument();
    expect(screen.queryByLabelText("验证码")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("新密码")).not.toBeInTheDocument();

    // 防枚举（需求第 27 条）的前端一半：用户名不存在时替身同样给 null，
    // 页面显示同一句
    await user.clear(screen.getByLabelText("用户名"));
    await user.type(screen.getByLabelText("用户名"), "nobody");
    await user.click(screen.getByRole("button", { name: "提交" }));
    await vi.waitFor(() =>
      expect(sendPasswordResetCode).toHaveBeenLastCalledWith({
        username: "nobody",
      }),
    );
    expect(
      screen.getByText("这个账号没有绑定手机号，请联系产品负责人重置"),
    ).toBeInTheDocument();
    expect(screen.queryByLabelText("验证码")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("新密码")).not.toBeInTheDocument();
  });

  it("用户名空着提交时提示必填，不发接口请求（WEB-U75）", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await user.click(screen.getByRole("button", { name: "提交" }));

    await vi.waitFor(() => {
      expect(screen.getByText("请输入用户名")).toBeInTheDocument();
    });
    expect(sendPasswordResetCode).not.toHaveBeenCalled();
  });

  it("提交验证码和新密码后提示用新密码登录并给出去登录的链接，不自动登录（WEB-U76）", async () => {
    sendPasswordResetCode.mockResolvedValue({
      phoneMasked: MASKED_PHONE,
    });
    resetPassword.mockResolvedValue(undefined);
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await submitUsernameAndReachReset(user);
    await fillResetForm(user, "123456", "correct-horse-battery");
    await user.click(screen.getByRole("button", { name: "提交" }));

    // 正文只有接口要的三样，确认密码不发给接口
    await vi.waitFor(() => expect(resetPassword).toHaveBeenCalledTimes(1));
    expect(resetPassword).toHaveBeenCalledWith({
      username: "alice",
      code: "123456",
      newPassword: "correct-horse-battery",
    });
    await vi.waitFor(() => {
      expect(
        screen.getByText("密码已重置，请用新密码登录"),
      ).toBeInTheDocument();
    });
    expect(screen.getByRole("link", { name: "去登录" })).toHaveAttribute(
      "href",
      "/login",
    );
    // 不自动登录：登录接口没被调、也没有跳转
    expect(login).not.toHaveBeenCalled();
    expect(replace).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
    expect(screen.queryByLabelText("验证码")).not.toBeInTheDocument();
  });

  it("提交返回 ACC_PASSWORD_WEAK 时提示条显示接口说明，验证码保留、改好直接重交（WEB-U77）", async () => {
    sendPasswordResetCode.mockResolvedValue({
      phoneMasked: MASKED_PHONE,
    });
    resetPassword
      .mockRejectedValueOnce(
        new ApiError("ACC_PASSWORD_WEAK", "密码强度不够，请换一个更强的密码"),
      )
      .mockResolvedValueOnce(undefined);
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await submitUsernameAndReachReset(user);
    // 12345678 过得了客户端的长度校验，被服务端的口令规则拦下
    await fillResetForm(user, "123456", "12345678");
    await user.click(screen.getByRole("button", { name: "提交" }));

    // 口令规则的错对不上输入框，落在表单上方的提示条里
    await vi.waitFor(() => {
      expect(
        screen
          .getByText("密码强度不够，请换一个更强的密码")
          .closest(".ant-alert"),
      ).toBeInTheDocument();
    });
    // 已填的验证码保留（需求第 30 条：口令不合规则验证码不作废）
    expect(screen.getByLabelText("验证码")).toHaveValue("123456");

    // 改好密码直接重交：重置接口被调第二次，发码接口没有被再调
    await user.clear(screen.getByLabelText("新密码"));
    await user.type(screen.getByLabelText("新密码"), "correct-horse-battery");
    await user.clear(screen.getByLabelText("确认密码"));
    await user.type(screen.getByLabelText("确认密码"), "correct-horse-battery");
    await user.click(screen.getByRole("button", { name: "提交" }));

    await vi.waitFor(() => expect(resetPassword).toHaveBeenCalledTimes(2));
    expect(resetPassword).toHaveBeenLastCalledWith({
      username: "alice",
      code: "123456",
      newPassword: "correct-horse-battery",
    });
    expect(sendPasswordResetCode).toHaveBeenCalledTimes(1);
    await vi.waitFor(() => {
      expect(
        screen.getByText("密码已重置，请用新密码登录"),
      ).toBeInTheDocument();
    });
  });

  it("提交返回 ACC_VERIFICATION_CODE_INVALID 时提示条显示，60 秒后可重新获取（WEB-U77）", async () => {
    sendPasswordResetCode.mockResolvedValue({
      phoneMasked: MASKED_PHONE,
    });
    resetPassword.mockRejectedValue(
      new ApiError("ACC_VERIFICATION_CODE_INVALID", "验证码错误或已过期"),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await submitUsernameAndReachReset(user);
    await fillResetForm(user, "000000", "correct-horse-battery");
    await user.click(screen.getByRole("button", { name: "提交" }));

    await vi.waitFor(() => {
      expect(
        screen.getByText("验证码错误或已过期").closest(".ant-alert"),
      ).toBeInTheDocument();
    });
    // 第二步还在：掩码行不重填（手机号不用重填，需求第 6 条）
    expect(
      screen.getByText(`验证码将发送到 ${MASKED_PHONE}`),
    ).toBeInTheDocument();

    // 拨钟之前先钉住按钮还在倒计时里，“恢复可点”就不是恒真的断言
    expect(
      screen.getByRole("button", { name: /秒后可重新发送/ }),
    ).toBeDisabled();
    // 假定时器拨 60 秒：“重新获取”（发送验证码）恢复可点
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    const sendButton = screen.getByRole("button", { name: "发送验证码" });
    expect(sendButton).toBeEnabled();

    // 重发从第一步的状态里带用户名，不依赖输入框还在
    await user.click(sendButton);
    await vi.waitFor(() =>
      expect(sendPasswordResetCode).toHaveBeenCalledTimes(2),
    );
    expect(sendPasswordResetCode).toHaveBeenLastCalledWith({
      username: "alice",
    });
    await vi.waitFor(() => {
      expect(
        screen.getByRole("button", { name: /秒后可重新发送/ }),
      ).toBeDisabled();
    });
  });

  it("提交返回 VALIDATION_FAILED 带 code 明细时说明落在验证码输入框下（WEB-U77）", async () => {
    sendPasswordResetCode.mockResolvedValue({
      phoneMasked: MASKED_PHONE,
    });
    resetPassword.mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "提交的内容有不符合要求的地方", {
        details: [
          {
            field: "code",
            code: "PATTERN",
            message: "请输入 6 位数字的验证码",
          },
        ],
      }),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await submitUsernameAndReachReset(user);
    await fillResetForm(user, "123456", "correct-horse-battery");
    await user.click(screen.getByRole("button", { name: "提交" }));

    await vi.waitFor(() => {
      const detail = screen.getByText("请输入 6 位数字的验证码");
      // 对得上字段的明细落到输入框下，不在表单上方的提示条里
      expect(detail.closest(".ant-form-item")).toContainElement(
        screen.getByLabelText("验证码"),
      );
      expect(detail.closest(".ant-alert")).not.toBeInTheDocument();
    });
  });

  it("换一个用户名提交撞上限流时，收掉上一条“没有绑定手机号”的提示（修复轮）", async () => {
    // 先给甲拿到“没有绑定手机号”的提示；乙的提交撞上发码限流
    sendPasswordResetCode
      .mockResolvedValueOnce({ phoneMasked: null })
      .mockRejectedValueOnce(
        new ApiError("ACC_SMS_TOO_FREQUENT", "发送验证码太频繁，请稍后再试"),
      );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await user.type(screen.getByLabelText("用户名"), "alice");
    await user.click(screen.getByRole("button", { name: "提交" }));
    await vi.waitFor(() => {
      expect(
        screen.getByText("这个账号没有绑定手机号，请联系产品负责人重置"),
      ).toBeInTheDocument();
    });

    // 换乙提交：提示条只剩新的错误，指着甲的那句不在了
    await user.clear(screen.getByLabelText("用户名"));
    await user.type(screen.getByLabelText("用户名"), "bob");
    await user.click(screen.getByRole("button", { name: "提交" }));
    await vi.waitFor(() => {
      expect(
        screen.getByText("发送验证码太频繁，请稍后再试").closest(".ant-alert"),
      ).toBeInTheDocument();
    });
    expect(
      screen.queryByText("这个账号没有绑定手机号，请联系产品负责人重置"),
    ).not.toBeInTheDocument();
  });

  it("重发返回为空折回第一步后用户名还在，再进第二步旧输入不回填（修复轮）", async () => {
    // 第一步发码成功、第二步里重发返回为空（这期间解绑了手机号）、
    // 之后重新提交（替身再次返回掩码）
    sendPasswordResetCode
      .mockResolvedValueOnce({ phoneMasked: MASKED_PHONE })
      .mockResolvedValueOnce({ phoneMasked: null })
      .mockResolvedValueOnce({ phoneMasked: MASKED_PHONE });
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderForm(<ForgotPasswordForm />);

    await submitUsernameAndReachReset(user);
    // 留下这一轮的输入，等倒计时到期后重发
    await fillResetForm(user, "123456", "correct-horse-battery");
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    await user.click(screen.getByRole("button", { name: "发送验证码" }));

    // 折回第一步：同一句“没有绑定手机号”，第二步的三个输入框和倒计时按钮都不在
    await vi.waitFor(() => {
      expect(
        screen.getByText("这个账号没有绑定手机号，请联系产品负责人重置"),
      ).toBeInTheDocument();
    });
    expect(screen.queryByLabelText("验证码")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("新密码")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("确认密码")).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "发送验证码" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /秒后可重新发送/ }),
    ).not.toBeInTheDocument();
    // 用户名还在输入框里，不用重填
    expect(screen.getByLabelText("用户名")).toHaveValue("alice");

    // 重新提交进第二步：上一轮的验证码和新密码不回填（旧码多半已失效）
    await user.click(screen.getByRole("button", { name: "提交" }));
    await vi.waitFor(() => {
      expect(
        screen.getByText(`验证码将发送到 ${MASKED_PHONE}`),
      ).toBeInTheDocument();
    });
    expect(screen.getByLabelText("验证码")).toHaveValue("");
    expect(screen.getByLabelText("新密码")).toHaveValue("");
  });
});
