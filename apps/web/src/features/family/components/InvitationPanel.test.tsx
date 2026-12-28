import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { issueInvitation } from "../api";
import { aFamily, anInvitation } from "../test-fixtures";
import { formatInvitationExpiry, InvitationPanel } from "./InvitationPanel";

// 动作成功后的刷新换成替身：看它有没有被调
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ issueInvitation: vi.fn() }));

/** 测试用的渲染：包上 antd 的 App（提示从它的上下文取）。 */
function renderPanel(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
    </ConfigProvider>,
  );
}

/** jsdom 的源（vitest 的 jsdom 环境默认地址是 http://localhost:3000/）。 */
const ORIGIN = window.location.origin;

/** 把剪贴板换成替身（WEB-U13 用例给的做法，jsdom 下可行，探针验过）。
 * `userEvent.setup()` 会在 navigator 上挂它自己的剪贴板替身（getter，可配置），
 * 先卸掉再装上用例给的替身，两种写法互不干扰。 */
function stubClipboard(
  writeText: () => Promise<void> = () => Promise.resolve(),
) {
  delete (navigator as unknown as { clipboard?: unknown }).clipboard;
  Object.assign(navigator, { clipboard: { writeText: vi.fn(writeText) } });
}

function thePanel(
  overrides: {
    family?: Parameters<typeof aFamily>[0];
    invitation?: Parameters<typeof anInvitation>[0] | null;
  } = {},
) {
  return (
    <InvitationPanel
      family={aFamily(overrides.family)}
      invitation={
        overrides.invitation === undefined
          ? anInvitation()
          : overrides.invitation === null
            ? null
            : anInvitation(overrides.invitation)
      }
    />
  );
}

describe("邀请（WEB-U10 到 WEB-U13）", () => {
  beforeEach(() => {
    vi.mocked(issueInvitation).mockReset();
    refresh.mockClear();
    // 上一条用例装上去的剪贴板替身会留在 navigator 上，先卸掉
    delete (navigator as unknown as { clipboard?: unknown }).clipboard;
  });

  it("有有效邀请：邀请码 4 位一组、复制邀请码、链接、复制链接、二维码、有效期至、重新生成（WEB-U10）", () => {
    const { container } = renderPanel(thePanel());

    expect(screen.getByText("ABCD-EFGH")).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "复制邀请码" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(`${ORIGIN}/join?code=ABCDEFGH`),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "复制链接" }),
    ).toBeInTheDocument();
    // 二维码：qrcode.react 的 QRCodeSVG 渲染出一个 svg，尺寸是 256（评审轻微 3）
    const qr = container.querySelector("svg");
    expect(qr).not.toBeNull();
    expect(qr?.getAttribute("width")).toBe("256");
    expect(qr?.getAttribute("height")).toBe("256");
    expect(screen.getByText("扫码打开邀请链接")).toBeInTheDocument();
    expect(
      screen.getByText(
        `有效期至：${formatInvitationExpiry("2027-01-03T08:00:00Z")}`,
      ),
    ).toBeInTheDocument();
    // 有效期至的格式有独立锁：YYYY-MM-DD HH:mm，不是只和同一个函数互证（评审轻微 2）
    expect(formatInvitationExpiry("2027-01-03T08:00:00Z")).toMatch(
      /^\d{4}-\d{2}-\d{2} \d{2}:\d{2}$/,
    );
    expect(
      screen.getByRole("button", { name: "重新生成" }),
    ).toBeInTheDocument();
  });

  it("点“重新生成”，确认框出现，先取消：不调接口（WEB-U11）", async () => {
    const user = userEvent.setup();
    renderPanel(thePanel());

    await user.click(screen.getByRole("button", { name: "重新生成" }));
    expect(await screen.findByText(/现在的邀请码会失效/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "取消" }));

    expect(issueInvitation).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("点“重新生成”并确认后调生成邀请的接口一次，然后重新取数（WEB-U11）", async () => {
    const user = userEvent.setup();
    vi.mocked(issueInvitation).mockResolvedValue(anInvitation());
    renderPanel(thePanel());

    await user.click(screen.getByRole("button", { name: "重新生成" }));
    await user.click(
      await screen.findByRole("button", { name: "确认重新生成" }),
    );

    await waitFor(() => expect(issueInvitation).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("没有有效邀请：说明文字和“生成邀请”；点后调接口一次并重新取数", async () => {
    const user = userEvent.setup();
    vi.mocked(issueInvitation).mockResolvedValue(anInvitation());
    renderPanel(thePanel({ invitation: null }));

    expect(screen.getByText(/还没有有效的邀请/)).toBeInTheDocument();
    const button = screen.getByRole("button", { name: "生成邀请" });
    expect(button).toBeEnabled();
    await user.click(button);

    await waitFor(() => expect(issueInvitation).toHaveBeenCalledTimes(1));
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("家庭已满 10 人：“生成邀请”不能点，旁边写明家庭已满（WEB-U12）", () => {
    renderPanel(thePanel({ invitation: null, family: { memberCount: 10 } }));

    expect(screen.getByRole("button", { name: "生成邀请" })).toBeDisabled();
    expect(screen.getByText(/家庭已满/)).toBeInTheDocument();
  });

  it("点“复制邀请码”，剪贴板拒绝（替身抛错）：提示“请手动复制”，邀请码和链接仍然显示着（WEB-U13）", async () => {
    const user = userEvent.setup();
    stubClipboard(() => Promise.reject(new Error("denied")));
    renderPanel(thePanel());

    await user.click(screen.getByRole("button", { name: "复制邀请码" }));

    expect(await screen.findByText("请手动复制")).toBeInTheDocument();
    expect(screen.getByText("ABCD-EFGH")).toBeInTheDocument();
    expect(
      screen.getByText(`${ORIGIN}/join?code=ABCDEFGH`),
    ).toBeInTheDocument();
  });

  it("点“复制链接”，剪贴板拒绝：同样提示“请手动复制”（WEB-U13）", async () => {
    const user = userEvent.setup();
    stubClipboard(() => Promise.reject(new Error("denied")));
    renderPanel(thePanel());

    await user.click(screen.getByRole("button", { name: "复制链接" }));

    expect(await screen.findByText("请手动复制")).toBeInTheDocument();
  });

  it("复制成功：writeText 收到邀请码，不提示（WEB-U13 的另一面）", async () => {
    const user = userEvent.setup();
    const writeText = vi.fn(() => Promise.resolve());
    stubClipboard(writeText);
    renderPanel(thePanel());

    await user.click(screen.getByRole("button", { name: "复制邀请码" }));

    await waitFor(() => expect(writeText).toHaveBeenCalledWith("ABCDEFGH"));
    expect(screen.queryByText("请手动复制")).not.toBeInTheDocument();
  });
});
