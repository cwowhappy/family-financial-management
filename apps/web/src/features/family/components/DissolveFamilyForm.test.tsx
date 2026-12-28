import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { ApiError } from "@/lib/api-client";
import type { DissolveFamilyRequest } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { selectCurrentLedger } from "@/features/ledger/api";
import { dissolveFamily } from "../api";
import { aFamily } from "../test-fixtures";
import { DissolveFamilyForm } from "./DissolveFamilyForm";

// 解散成功后先切账本再刷新，两个都换成替身
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));
vi.mock("../api", () => ({ dissolveFamily: vi.fn() }));
vi.mock("@/features/ledger/api", () => ({
  selectCurrentLedger: vi.fn(),
}));

const PERSONAL_LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d";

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

describe("解散家庭（WEB-U19）", () => {
  beforeEach(() => {
    vi.mocked(dissolveFamily).mockReset();
    vi.mocked(selectCurrentLedger).mockReset();
    refresh.mockClear();
  });

  it("确认的说明写明家庭账本的数据将全部删除、无法恢复", () => {
    renderForm(
      <DissolveFamilyForm
        family={aFamily()}
        personalLedgerId={PERSONAL_LEDGER_ID}
      />,
    );

    expect(screen.getByText(/家庭账本的数据将全部删除/)).toBeInTheDocument();
    expect(screen.getByText(/无法恢复/)).toBeInTheDocument();
  });

  it("名称不对时确认按钮不能点；输对之后能点", async () => {
    const user = userEvent.setup();
    renderForm(
      <DissolveFamilyForm
        family={aFamily({ name: "张家" })}
        personalLedgerId={PERSONAL_LEDGER_ID}
      />,
    );
    const confirm = screen.getByRole("button", { name: "确认解散" });
    expect(confirm).toBeDisabled();

    await user.type(screen.getByLabelText("家庭名称"), "李家");
    expect(confirm).toBeDisabled();

    await user.clear(screen.getByLabelText("家庭名称"));
    // 带上首尾空白也算对（去掉空白后比较）
    await user.type(screen.getByLabelText("家庭名称"), " 张家 ");
    expect(confirm).toBeEnabled();
  });

  it("确认后调解散的接口一次，正文是家庭名称，成功后先把当前账本切到个人账本、再刷新（WEB-U19）", async () => {
    const user = userEvent.setup();
    vi.mocked(dissolveFamily).mockResolvedValue(undefined);
    vi.mocked(selectCurrentLedger).mockResolvedValue({
      currentLedgerId: PERSONAL_LEDGER_ID,
    });
    renderForm(
      <DissolveFamilyForm
        family={aFamily({ name: "张家" })}
        personalLedgerId={PERSONAL_LEDGER_ID}
      />,
    );

    await user.type(screen.getByLabelText("家庭名称"), "张家");
    await user.click(screen.getByRole("button", { name: "确认解散" }));

    await waitFor(() => expect(dissolveFamily).toHaveBeenCalledTimes(1));
    const body = vi.mocked(dissolveFamily).mock
      .calls[0]?.[0] as DissolveFamilyRequest;
    expect(body.name).toBe("张家");
    await waitFor(() =>
      expect(selectCurrentLedger).toHaveBeenCalledWith(PERSONAL_LEDGER_ID),
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    // 次序：先解散，再切账本，最后刷新
    expect(vi.mocked(dissolveFamily).mock.invocationCallOrder[0]).toBeLessThan(
      vi.mocked(selectCurrentLedger).mock.invocationCallOrder[0] ?? 0,
    );
    expect(
      vi.mocked(selectCurrentLedger).mock.invocationCallOrder[0],
    ).toBeLessThan(refresh.mock.invocationCallOrder[0] ?? 0);
  });

  it("解散失败时接口的说明显示在表单旁边，不切账本、不刷新", async () => {
    const user = userEvent.setup();
    vi.mocked(dissolveFamily).mockRejectedValue(
      new ApiError("ACC_DISSOLVE_NAME_MISMATCH", "输入的名称和家庭名称不一致"),
    );
    renderForm(
      <DissolveFamilyForm
        family={aFamily({ name: "张家" })}
        personalLedgerId={PERSONAL_LEDGER_ID}
      />,
    );

    await user.type(screen.getByLabelText("家庭名称"), "张家");
    await user.click(screen.getByRole("button", { name: "确认解散" }));

    expect(
      await screen.findByText("输入的名称和家庭名称不一致"),
    ).toBeInTheDocument();
    expect(selectCurrentLedger).not.toHaveBeenCalled();
    expect(refresh).not.toHaveBeenCalled();
  });
});
