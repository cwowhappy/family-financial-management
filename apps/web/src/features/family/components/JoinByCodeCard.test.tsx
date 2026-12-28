import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { JoinByCodeCard } from "./JoinByCodeCard";

// 跳转换成替身：去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh: vi.fn() }),
}));

function renderCard() {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <JoinByCodeCard />
    </ConfigProvider>,
  );
}

describe("凭邀请码加入的卡片（WEB-U06）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("邀请码留空点“查看邀请”：提示“请输入邀请码”，不跳转（WEB-U06）", async () => {
    const user = userEvent.setup();
    renderCard();

    await user.click(screen.getByRole("button", { name: "查看邀请" }));

    expect(await screen.findByText("请输入邀请码")).toBeInTheDocument();
    expect(push).not.toHaveBeenCalled();
  });

  it("输“ abcd-efgh ”点“查看邀请”：规范化成 ABCDEFGH 后转到 /join?code=ABCDEFGH（WEB-U06）", async () => {
    const user = userEvent.setup();
    renderCard();

    await user.type(screen.getByLabelText("邀请码"), " abcd-efgh ");
    await user.click(screen.getByRole("button", { name: "查看邀请" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/join?code=ABCDEFGH");
  });

  it("守卫：输 3 个字点“查看邀请”照样跳转（只做提示和规范化，不做硬校验；短码交给加入页去核对）", async () => {
    const user = userEvent.setup();
    renderCard();

    await user.type(screen.getByLabelText("邀请码"), "abc");
    await user.click(screen.getByRole("button", { name: "查看邀请" }));

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/join?code=ABC");
  });
});
