import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { ApiError } from "@/lib/api-client";
import { selectCurrentLedger } from "@/features/ledger/api";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { leaveFamily } from "../api";
import { LeaveFamilyButton } from "./LeaveFamilyButton";

// 退出成功后先切账本再刷新，两个都换成替身
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));
vi.mock("../api", () => ({ leaveFamily: vi.fn() }));
vi.mock("@/features/ledger/api", () => ({
  selectCurrentLedger: vi.fn(),
}));

const PERSONAL_LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d";

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderButton(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

describe("退出家庭（WEB-U17）", () => {
  beforeEach(() => {
    vi.mocked(leaveFamily).mockReset();
    vi.mocked(selectCurrentLedger).mockReset();
    refresh.mockClear();
  });

  it("点“退出家庭”，确认框写明会失去家庭账本的访问权、留下的流水保留；先取消：不调接口", async () => {
    const user = userEvent.setup();
    renderButton(<LeaveFamilyButton personalLedgerId={PERSONAL_LEDGER_ID} />);

    await user.click(screen.getByRole("button", { name: "退出家庭" }));
    expect(await screen.findByText(/失去家庭账本的访问权/)).toBeInTheDocument();
    expect(screen.getByText(/留下的流水会保留/)).toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "取消" }));

    expect(leaveFamily).not.toHaveBeenCalled();
    expect(selectCurrentLedger).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("确认后调退出的接口一次，成功后先把当前账本切到个人账本、再刷新（WEB-U17）", async () => {
    const user = userEvent.setup();
    vi.mocked(leaveFamily).mockResolvedValue(undefined);
    vi.mocked(selectCurrentLedger).mockResolvedValue({
      currentLedgerId: PERSONAL_LEDGER_ID,
    });
    renderButton(<LeaveFamilyButton personalLedgerId={PERSONAL_LEDGER_ID} />);

    await user.click(screen.getByRole("button", { name: "退出家庭" }));
    await user.click(await screen.findByRole("button", { name: "确认退出" }));

    await waitFor(() => expect(leaveFamily).toHaveBeenCalledTimes(1));
    await waitFor(() =>
      expect(selectCurrentLedger).toHaveBeenCalledWith(PERSONAL_LEDGER_ID),
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    // 次序：先退出，再切账本，最后刷新
    expect(vi.mocked(leaveFamily).mock.invocationCallOrder[0]).toBeLessThan(
      vi.mocked(selectCurrentLedger).mock.invocationCallOrder[0] ?? 0,
    );
    expect(
      vi.mocked(selectCurrentLedger).mock.invocationCallOrder[0],
    ).toBeLessThan(refresh.mock.invocationCallOrder[0] ?? 0);
  });

  it("退出失败时接口的说明显示在按钮旁边，不切账本、不刷新", async () => {
    const user = userEvent.setup();
    vi.mocked(leaveFamily).mockRejectedValue(
      new ApiError("ACC_ADMIN_CANNOT_LEAVE", "管理员要先转让管理员才能退出"),
    );
    renderButton(<LeaveFamilyButton personalLedgerId={PERSONAL_LEDGER_ID} />);

    await user.click(screen.getByRole("button", { name: "退出家庭" }));
    await user.click(await screen.findByRole("button", { name: "确认退出" }));

    expect(
      await screen.findByText("管理员要先转让管理员才能退出"),
    ).toBeInTheDocument();
    expect(selectCurrentLedger).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });
});
