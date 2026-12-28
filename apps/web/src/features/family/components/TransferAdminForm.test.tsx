import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { ApiError } from "@/lib/api-client";
import type { TransferAdminRequest } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { transferFamilyAdmin } from "../api";
import { aFamily, aMembership } from "../test-fixtures";
import { TransferAdminForm } from "./TransferAdminForm";

// 动作成功后的刷新换成替身：看它有没有被调
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ transferFamilyAdmin: vi.fn() }));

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

describe("转让管理员（WEB-U16）", () => {
  beforeEach(() => {
    vi.mocked(transferFamilyAdmin).mockReset();
    refresh.mockClear();
  });

  it("从状态正常的成员里排除自己选一个人，确认后调转让的接口一次，正文是选中的成员关系，然后重新取数", async () => {
    const user = userEvent.setup();
    vi.mocked(transferFamilyAdmin).mockResolvedValue(aFamily());
    renderForm(
      <TransferAdminForm
        memberships={[
          aMembership(),
          aMembership({
            id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72",
            userId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
            username: "li",
            nickname: "小李",
            role: "MEMBER",
            joinMethod: "INVITED",
          }),
        ]}
        myMembershipId="0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c61"
      />,
    );

    // 自己不在选项里，能选的是 李四
    await user.click(screen.getByRole("combobox", { name: "新管理员" }));
    const options = await screen.findAllByRole("option");
    expect(options).toHaveLength(1);
    expect(options[0]).toHaveTextContent("小李（li）");
    await user.click(options[0]);
    await user.click(screen.getByRole("button", { name: "确认转让" }));

    await waitFor(() => expect(transferFamilyAdmin).toHaveBeenCalledTimes(1));
    const body = vi.mocked(transferFamilyAdmin).mock
      .calls[0]?.[0] as TransferAdminRequest;
    expect(body.membershipId).toBe("0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72");
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("家庭只有他一人：选不到人，写明家庭只有一位成员、可以先解散家庭（WEB-U16）", () => {
    renderForm(
      <TransferAdminForm
        memberships={[aMembership()]}
        myMembershipId="0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c61"
      />,
    );

    expect(
      screen.queryByRole("combobox", { name: "新管理员" }),
    ).not.toBeInTheDocument();
    expect(screen.getByText(/家庭只有一位成员/)).toBeInTheDocument();
    expect(screen.getByText(/可以先解散家庭/)).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "确认转让" }),
    ).not.toBeInTheDocument();
  });

  it("转让失败时接口的说明显示在表单旁边，不刷新", async () => {
    const user = userEvent.setup();
    vi.mocked(transferFamilyAdmin).mockRejectedValue(
      new ApiError(
        "ACC_ADMIN_TRANSFER_TARGET_INVALID",
        "接任的不是这个家庭里的成员",
      ),
    );
    renderForm(
      <TransferAdminForm
        memberships={[
          aMembership(),
          aMembership({
            id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72",
            userId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
            username: "li",
            nickname: "小李",
            role: "MEMBER",
            joinMethod: "INVITED",
          }),
        ]}
        myMembershipId="0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c61"
      />,
    );

    await user.click(screen.getByRole("combobox", { name: "新管理员" }));
    await user.click(await screen.findByRole("option", { name: "小李（li）" }));
    await user.click(screen.getByRole("button", { name: "确认转让" }));

    expect(
      await screen.findByText("接任的不是这个家庭里的成员"),
    ).toBeInTheDocument();
    expect(refresh).not.toHaveBeenCalled();
  });
});
