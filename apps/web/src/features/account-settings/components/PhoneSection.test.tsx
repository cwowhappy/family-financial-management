import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ApiError } from "@/lib/api-client";
import type { ReactElement } from "react";
import type { UserResponse } from "@/lib/api/types.gen";
import { bindPhone, sendPhoneCode, unbindPhone } from "../api";
import { PhoneSection } from "./PhoneSection";

// 路由的跳转换成替身：绑定成功后组件只刷新登录态，看替身有没有被调
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ replace, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({
  sendPhoneCode: vi.fn(),
  bindPhone: vi.fn(),
  unbindPhone: vi.fn(),
}));

/** 测试用的渲染壳：提示从 antd 的 App 上下文取，重渲染时也要带着同一层。 */
function wrap(ui: ReactElement) {
  return (
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
    </ConfigProvider>
  );
}

function renderSection(ui: ReactElement) {
  return render(wrap(ui));
}

/** 造一个用户，缺省是没绑手机号的 alice。 */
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

/** 点开绑定表单、填手机号并点发送验证码。 */
async function revealAndSendCode(user: ReturnType<typeof userEvent.setup>) {
  await user.click(screen.getByRole("button", { name: "绑定" }));
  await user.type(screen.getByLabelText("手机号"), "13900000002");
  await user.click(screen.getByRole("button", { name: "发送验证码" }));
}

describe("手机号一项（WEB-U71、WEB-U77）", () => {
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
    vi.mocked(sendPhoneCode).mockReset();
    vi.mocked(bindPhone).mockReset();
    vi.mocked(unbindPhone).mockReset();
    replace.mockClear();
    refresh.mockClear();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it("三步绑定：发码一次、60 秒倒计时后恢复、提交带手机号和验证码、成功后刷新（WEB-U71）", async () => {
    vi.mocked(sendPhoneCode).mockResolvedValue(undefined);
    vi.mocked(bindPhone).mockResolvedValue(
      aUser({
        phone: "+8613900000002",
        phoneBoundAt: "2026-12-30T10:00:00Z",
      }),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const { rerender } = renderSection(<PhoneSection user={aUser()} />);

    await user.click(screen.getByRole("button", { name: "绑定" }));
    await user.type(screen.getByLabelText("手机号"), "13900000002");
    await user.click(screen.getByRole("button", { name: "发送验证码" }));

    await vi.waitFor(() => expect(sendPhoneCode).toHaveBeenCalledTimes(1));
    expect(sendPhoneCode).toHaveBeenCalledWith({ phone: "13900000002" });
    // 发出后按钮暂时不能点，出现倒计时（需求第 7 条）
    await vi.waitFor(() => {
      expect(
        screen.getByRole("button", { name: /秒后可重新发送/ }),
      ).toBeDisabled();
    });

    // 用假定时器把 60 秒拨完：按钮恢复可点、倒计时消失
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    const sendButton = screen.getByRole("button", { name: "发送验证码" });
    expect(sendButton).toBeEnabled();
    expect(
      screen.queryByRole("button", { name: /秒后可重新发送/ }),
    ).not.toBeInTheDocument();

    await user.type(screen.getByLabelText("验证码"), "123456");
    // 提交的是表单的“绑定”按钮，不是发送验证码的按钮
    await user.click(screen.getByRole("button", { name: "绑定" }));

    await vi.waitFor(() => expect(bindPhone).toHaveBeenCalledTimes(1));
    expect(bindPhone).toHaveBeenCalledWith({
      phone: "13900000002",
      code: "123456",
    });
    // 绑定成功后刷新登录态（页面重新取 /users/me）
    await vi.waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));

    // 刷新让页面拿到绑定后的用户，这里用重渲染模拟服务端交来的新属性
    rerender(
      wrap(
        <PhoneSection
          user={aUser({
            phone: "+8613900000002",
            phoneBoundAt: "2026-12-30T10:00:00Z",
          })}
        />,
      ),
    );
    expect(screen.getByText("已绑定")).toBeInTheDocument();
    // 接口返回 E.164，页面显示时去掉 +86（设计 4.2）
    expect(screen.getByText("13900000002")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "解绑" })).toBeInTheDocument();
  });

  it("绑定后再解绑：回到未绑定的形态，残留的三步表单和提示不留下（WEB-U69、WEB-U72）", async () => {
    vi.mocked(sendPhoneCode).mockRejectedValue(
      new ApiError("ACC_SMS_TOO_FREQUENT", "发送太频繁，请稍后再试"),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    const { rerender } = renderSection(<PhoneSection user={aUser()} />);

    // 展开表单、发码失败，留下三步表单和一条提示
    await revealAndSendCode(user);
    await vi.waitFor(() => {
      expect(
        screen.getByText("发送太频繁，请稍后再试").closest(".ant-alert"),
      ).toBeInTheDocument();
    });

    // 绑定成功：页面刷新后交来已绑定的用户
    rerender(
      wrap(
        <PhoneSection
          user={aUser({
            phone: "+8613900000002",
            phoneBoundAt: "2026-12-30T10:00:00Z",
          })}
        />,
      ),
    );
    expect(screen.getByText("已绑定")).toBeInTheDocument();

    // 解绑成功：页面刷新后交回未绑定的用户——不能把上一轮的三步表单
    // （旧号码、验证码框、旧提示）留给解绑后的页面
    rerender(wrap(<PhoneSection user={aUser()} />));
    expect(screen.getByText("未绑定")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "绑定" })).toBeInTheDocument();
    expect(screen.queryByLabelText("手机号")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("验证码")).not.toBeInTheDocument();
    expect(
      screen.queryByText("发送太频繁，请稍后再试"),
    ).not.toBeInTheDocument();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("倒计时到期后可以重发（重发钉住）", async () => {
    vi.mocked(sendPhoneCode).mockResolvedValue(undefined);
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(<PhoneSection user={aUser()} />);

    await revealAndSendCode(user);
    await vi.waitFor(() => expect(sendPhoneCode).toHaveBeenCalledTimes(1));
    act(() => {
      vi.advanceTimersByTime(60_000);
    });

    // 恢复可点后再点一次：重发的请求照发
    await user.click(screen.getByRole("button", { name: "发送验证码" }));
    await vi.waitFor(() => expect(sendPhoneCode).toHaveBeenCalledTimes(2));
    expect(sendPhoneCode).toHaveBeenLastCalledWith({ phone: "13900000002" });
  });

  it("手机号格式不对不发请求，说明落在输入框下（与服务端同一句文案）", async () => {
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(<PhoneSection user={aUser()} />);

    await user.click(screen.getByRole("button", { name: "绑定" }));
    await user.type(screen.getByLabelText("手机号"), "1390000000");
    await user.click(screen.getByRole("button", { name: "发送验证码" }));

    await vi.waitFor(() => {
      const detail = screen.getByText("请输入正确的手机号");
      expect(detail.closest(".ant-form-item")).toContainElement(
        screen.getByLabelText("手机号"),
      );
    });
    expect(sendPhoneCode).not.toHaveBeenCalled();
  });

  it("绑定提交返回 ACC_PHONE_ALREADY_BOUND 时提示条照旧，也刷新登录态", async () => {
    vi.mocked(sendPhoneCode).mockResolvedValue(undefined);
    vi.mocked(bindPhone).mockRejectedValue(
      new ApiError("ACC_PHONE_ALREADY_BOUND", "已绑定手机号"),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(<PhoneSection user={aUser()} />);

    await revealAndSendCode(user);
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    await user.type(screen.getByLabelText("验证码"), "123456");
    await user.click(screen.getByRole("button", { name: "绑定" }));

    // 服务端的数据已经变了（另一个会话刚绑上）：提示条照旧，登录态也刷新
    await vi.waitFor(() => {
      expect(
        screen.getByText("已绑定手机号").closest(".ant-alert"),
      ).toBeInTheDocument();
    });
    await vi.waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("绑定提交开始就清掉上一次的提示条", async () => {
    vi.mocked(sendPhoneCode).mockResolvedValue(undefined);
    vi.mocked(bindPhone)
      .mockRejectedValueOnce(
        new ApiError("ACC_PHONE_TAKEN", "这个手机号已被其它账号绑定"),
      )
      .mockResolvedValueOnce(
        aUser({
          phone: "+8613900000002",
          phoneBoundAt: "2026-12-30T10:00:00Z",
        }),
      );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(<PhoneSection user={aUser()} />);

    await revealAndSendCode(user);
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    await user.type(screen.getByLabelText("验证码"), "123456");
    await user.click(screen.getByRole("button", { name: "绑定" }));
    await vi.waitFor(() => {
      expect(
        screen.getByText("这个手机号已被其它账号绑定").closest(".ant-alert"),
      ).toBeInTheDocument();
    });

    // 改好重提：上一次的提示在提交开始就清掉，不再挂着
    await user.click(screen.getByRole("button", { name: "绑定" }));
    await vi.waitFor(() => {
      expect(
        screen.queryByText("这个手机号已被其它账号绑定"),
      ).not.toBeInTheDocument();
    });
    await vi.waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("解绑走的是解绑手机号的接口（父组件到对话框的接线）", async () => {
    vi.mocked(unbindPhone).mockResolvedValue(aUser());
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(
      <PhoneSection
        user={aUser({
          phone: "+8613900000002",
          phoneBoundAt: "2026-12-30T10:00:00Z",
        })}
      />,
    );

    await user.click(screen.getByRole("button", { name: "解绑" }));
    await user.type(screen.getByLabelText("当前密码"), "correct-horse-battery");
    await user.click(
      within(screen.getByRole("dialog")).getByRole("button", { name: "解绑" }),
    );

    await vi.waitFor(() => expect(unbindPhone).toHaveBeenCalledTimes(1));
    expect(unbindPhone).toHaveBeenCalledWith({
      currentPassword: "correct-horse-battery",
    });
    // 解绑成功后对话框关掉，登录态由共用的对话框刷新
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("发码返回 ACC_SMS_TOO_FREQUENT 时提示条显示接口的说明，手机号不用重填（WEB-U77）", async () => {
    vi.mocked(sendPhoneCode).mockRejectedValue(
      new ApiError("ACC_SMS_TOO_FREQUENT", "发送太频繁，请稍后再试"),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(<PhoneSection user={aUser()} />);

    await revealAndSendCode(user);

    await vi.waitFor(() => {
      // 业务错误码对不上输入框，显示在表单上方的提示条里
      expect(
        screen.getByText("发送太频繁，请稍后再试").closest(".ant-alert"),
      ).toBeInTheDocument();
    });
    expect(screen.getByLabelText("手机号")).toHaveValue("13900000002");
    expect(sendPhoneCode).toHaveBeenCalledTimes(1);
  });

  it("发码返回 ACC_SMS_SEND_FAILED 时提示条显示接口的说明（WEB-U77）", async () => {
    vi.mocked(sendPhoneCode).mockRejectedValue(
      new ApiError("ACC_SMS_SEND_FAILED", "验证码发送失败，请稍后重试"),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(<PhoneSection user={aUser()} />);

    await revealAndSendCode(user);

    await vi.waitFor(() => {
      expect(
        screen.getByText("验证码发送失败，请稍后重试").closest(".ant-alert"),
      ).toBeInTheDocument();
    });
  });

  it("绑定提交返回 ACC_PHONE_TAKEN 时提示条显示接口的说明，已填的不用重填（WEB-U77）", async () => {
    vi.mocked(sendPhoneCode).mockResolvedValue(undefined);
    vi.mocked(bindPhone).mockRejectedValue(
      new ApiError("ACC_PHONE_TAKEN", "这个手机号已被其它账号绑定"),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(<PhoneSection user={aUser()} />);

    await revealAndSendCode(user);
    act(() => {
      vi.advanceTimersByTime(60_000);
    });
    await user.type(screen.getByLabelText("验证码"), "123456");
    await user.click(screen.getByRole("button", { name: "绑定" }));

    await vi.waitFor(() => {
      expect(
        screen.getByText("这个手机号已被其它账号绑定").closest(".ant-alert"),
      ).toBeInTheDocument();
    });
    // 手机号和验证码都保留，不用重填
    expect(screen.getByLabelText("手机号")).toHaveValue("13900000002");
    expect(screen.getByLabelText("验证码")).toHaveValue("123456");
  });

  it("发码返回 VALIDATION_FAILED 带 phone 明细时说明落在手机号输入框下，不多出提示条（WEB-U77）", async () => {
    vi.mocked(sendPhoneCode).mockRejectedValue(
      new ApiError("VALIDATION_FAILED", "提交的内容有不符合要求的地方", {
        details: [
          {
            field: "phone",
            code: "INVALID_FORMAT",
            message: "请输入正确的手机号",
          },
        ],
      }),
    );
    const user = userEvent.setup({ advanceTimers: vi.advanceTimersByTime });
    renderSection(<PhoneSection user={aUser()} />);

    await revealAndSendCode(user);

    await vi.waitFor(() => {
      const detail = screen.getByText("请输入正确的手机号");
      // 对得上字段的明细落到输入框下，不在表单上方的提示条里
      expect(detail.closest(".ant-form-item")).toContainElement(
        screen.getByLabelText("手机号"),
      );
      expect(detail.closest(".ant-alert")).not.toBeInTheDocument();
      // 明细都落了框下就不该再有“请求没有成功”的提示条
      expect(screen.queryByText("请求没有成功")).not.toBeInTheDocument();
    });
  });
});
