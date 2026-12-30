import type { ReactElement } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { AppLinkButton } from "./AppLinkButton";

// 站内的客户端导航换成替身：点了之后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const prefetch = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, prefetch }),
}));

/** 渲染链接按钮：关掉波纹动效（jsdom 没有伪元素的计算样式）。 */
function renderLinkButton(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

describe("AppLinkButton（F-002 遗留第 11 条）", () => {
  beforeEach(() => {
    push.mockClear();
    prefetch.mockClear();
  });

  it("渲染出来只有一个可交互元素，href 落在它上面（不再是链接里包按钮）", () => {
    const { container } = renderLinkButton(
      <AppLinkButton href="/accounts/new" type="primary">
        添加账户
      </AppLinkButton>,
    );

    const interactive = container.querySelectorAll("a, button");
    expect(interactive).toHaveLength(1);
    expect(screen.getByRole("link", { name: "添加账户" })).toHaveAttribute(
      "href",
      "/accounts/new",
    );
  });

  it("普通的左键点击走客户端导航，原生的默认行为被拦下（F-002 遗留第 11 条）", async () => {
    const user = userEvent.setup();
    renderLinkButton(
      <AppLinkButton href="/transactions/new">记一笔</AppLinkButton>,
    );

    // 在 document 上听冒泡上来的点击：组件的处理先跑（事件目标是链接），
    // 冒泡到 document 时看 defaultPrevented 就知道默认行为有没有被拦
    let prevented: boolean | undefined;
    const listener = (event: MouseEvent) => {
      prevented = event.defaultPrevented;
    };
    document.addEventListener("click", listener);

    await user.click(screen.getByRole("link", { name: "记一笔" }));
    document.removeEventListener("click", listener);

    expect(push).toHaveBeenCalledTimes(1);
    expect(push).toHaveBeenCalledWith("/transactions/new");
    expect(prevented).toBe(true);
  });

  it("带 Ctrl 的点击不拦：浏览器自己开新标签页，不走客户端导航", async () => {
    const user = userEvent.setup();
    renderLinkButton(<AppLinkButton href="/accounts">管理账户</AppLinkButton>);

    let prevented: boolean | undefined;
    const listener = (event: MouseEvent) => {
      prevented = event.defaultPrevented;
    };
    document.addEventListener("click", listener);

    // 按住 Ctrl 再点（user.click 自身没有修饰键的参数，用键盘态按住）
    await user.keyboard("{Control>}");
    await user.click(screen.getByRole("link", { name: "管理账户" }));
    await user.keyboard("{/Control}");
    document.removeEventListener("click", listener);

    expect(push).not.toHaveBeenCalled();
    expect(prevented).toBe(false);
  });

  it("disabled 时不导航（antd 摘掉 href、加 aria-disabled）", async () => {
    const user = userEvent.setup();
    renderLinkButton(
      <AppLinkButton href="/accounts/new" disabled>
        添加账户
      </AppLinkButton>,
    );

    // disabled 的 Button 渲染成没有 href 的 <a aria-disabled>，不再是 link 角色
    const anchor = screen.getByText("添加账户").closest("a");
    expect(anchor).toHaveAttribute("aria-disabled", "true");
    await user.click(screen.getByText("添加账户"));

    expect(push).not.toHaveBeenCalled();
  });

  it("鼠标移入时预取目标页（保留 next/link 的预取习惯）", async () => {
    const user = userEvent.setup();
    renderLinkButton(<AppLinkButton href="/accounts">管理账户</AppLinkButton>);

    await user.hover(screen.getByRole("link", { name: "管理账户" }));

    expect(prefetch).toHaveBeenCalledWith("/accounts");
  });
});
