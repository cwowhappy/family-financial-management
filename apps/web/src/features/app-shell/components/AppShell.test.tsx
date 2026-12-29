import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { fetchLedgers, selectCurrentLedger } from "@/features/ledger/api";
import type { LedgerResponse } from "@/lib/api/types.gen";
import {
  aFamilyLedger,
  aLedger,
  aUser,
} from "@/features/app-shell/test-fixtures";
import { useCurrentLedger } from "./current-ledger";
import { AppShell } from "./AppShell";

// 页头里的 next/link、用户菜单和账本切换器要 useRouter：换成替身（去了哪里、
// 有没有刷新，看替身被调的情况）；外壳里导航后核对账本的组件还要
// usePathname/useSearchParams（替身返回固定的值，重渲染不当作导航）
const replace = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace, refresh }),
  usePathname: () => "/",
  useSearchParams: () => new URLSearchParams(),
}));

// 切换账本、回退后改记住的账本、导航后核对账本列表都调这个模块：换成替身，
// 断言调用的次数和正文
vi.mock("@/features/ledger/api", () => ({
  selectCurrentLedger: vi.fn(),
  fetchLedgers: vi.fn(),
}));

/** 页头交给外壳的账本列表项：只取 id、name、type（布局的映射）。 */
function aLedgerItem(ledger: LedgerResponse) {
  return { id: ledger.id, name: ledger.name, type: ledger.type };
}

/** 导航后核对用的账本列表响应：两项，当前的账本由调用处指定（外壳里的
    核对组件只读它的 currentLedgerId）。 */
function aLedgerListResponse(currentLedgerId: string) {
  return {
    currentLedgerId,
    fellBackToPersonal: false,
    items: [aLedger(), aFamilyLedger()],
  };
}

/** 外壳测试用的整棵树：提示从 antd 的 App 上下文取，包上真正的提供者；
    rerender 也要带着它（rerender 替换的是整个渲染树）。 */
function wrapShell(ui: ReactElement): ReactElement {
  return (
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
    </ConfigProvider>
  );
}

/**
 * 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）
 * 和两字按钮自动加的空格。
 */
function renderShell(ui: ReactElement) {
  return render(wrapShell(ui));
}

/** 只有一本个人账本的页头（默认的形态）。 */
function singleLedgerShell(fellBackToPersonal = false) {
  const ledger = aLedger();
  return {
    ledger,
    ui: (
      <AppShell
        user={aUser()}
        ledger={ledger}
        ledgers={[aLedgerItem(ledger)]}
        fellBackToPersonal={fellBackToPersonal}
      >
        <p>页面内容</p>
      </AppShell>
    ),
  };
}

/** 个人账本和家庭账本两项、当前是家庭账本“张家”的页头（WEB-U30 的前置）。 */
function familySwitcherShell(fellBackToPersonal = false) {
  const ledger = aFamilyLedger();
  return {
    ledger,
    ui: (
      <AppShell
        user={aUser()}
        ledger={ledger}
        ledgers={[aLedger(), aFamilyLedger()].map(aLedgerItem)}
        fellBackToPersonal={fellBackToPersonal}
      >
        <p>页面内容</p>
      </AppShell>
    ),
  };
}

describe("应用外壳", () => {
  beforeEach(() => {
    replace.mockClear();
    refresh.mockClear();
    vi.mocked(selectCurrentLedger).mockReset();
    // 导航后的核对取到和页头一致的当前账本：这些用例里不触发刷新
    vi.mocked(fetchLedgers).mockResolvedValue(
      aLedgerListResponse(aLedger().id),
    );
  });

  it("外壳渲染后取一次账本列表核对（F-004 WEB-U46）", async () => {
    const { ui } = singleLedgerShell();
    renderShell(ui);

    await waitFor(() => expect(fetchLedgers).toHaveBeenCalledTimes(1));
    // 取来的一致：不刷新
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(refresh).not.toHaveBeenCalled();
  });

  it("页头有产品名、七个导航项和账本的名称（F-004 WEB-U01、F-005 WEB-U47）", () => {
    const { ui } = singleLedgerShell();
    renderShell(ui);

    expect(
      screen.getByRole("link", { name: "家庭财务管理系统" }),
    ).toHaveAttribute("href", "/");
    expect(screen.getByRole("link", { name: "首页" })).toHaveAttribute(
      "href",
      "/",
    );
    expect(screen.getByRole("link", { name: "流水" })).toHaveAttribute(
      "href",
      "/transactions",
    );
    expect(screen.getByRole("link", { name: "账户" })).toHaveAttribute(
      "href",
      "/accounts",
    );
    expect(screen.getByRole("link", { name: "分类与标签" })).toHaveAttribute(
      "href",
      "/settings/categories",
    );
    // F-005 起有账本设置页：导航在“分类与标签”之后多一项“账本设置”（设计 4.1）
    expect(screen.getByRole("link", { name: "账本设置" })).toHaveAttribute(
      "href",
      "/settings/ledger",
    );
    // F-004 起有家庭页：导航在“分类与标签”之后多一项“家庭”（设计 4.1）。
    // /family 这个路由到 Task 13 才有，这个任务里点它是 404，这是预期的
    expect(screen.getByRole("link", { name: "家庭" })).toHaveAttribute(
      "href",
      "/family",
    );
    expect(screen.getByRole("link", { name: "设置" })).toHaveAttribute(
      "href",
      "/settings/account",
    );
    // 导航的顺序：首页、流水、账户、分类与标签、账本设置、家庭、设置（设计 4.1）
    const navLinks = Array.from(
      screen.getByRole("navigation").querySelectorAll("a"),
    );
    expect(navLinks.map((link) => link.textContent)).toEqual([
      "首页",
      "流水",
      "账户",
      "分类与标签",
      "账本设置",
      "家庭",
      "设置",
    ]);
    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.getByText("页面内容")).toBeInTheDocument();
  });

  it("WEB-U30：导航在账户后面有分类与标签，指向 /settings/categories", () => {
    const { ui } = singleLedgerShell();
    renderShell(ui);

    const navLinks = Array.from(
      screen.getByRole("navigation").querySelectorAll("a"),
    );
    const labels = navLinks.map((link) => link.textContent);
    expect(labels.indexOf("分类与标签")).toBe(labels.indexOf("账户") + 1);
    expect(screen.getByRole("link", { name: "分类与标签" })).toHaveAttribute(
      "href",
      "/settings/categories",
    );
  });

  it("WEB-U47：导航在分类与标签后面有账本设置（指向 /settings/ledger），再后面是家庭和设置，共七项", () => {
    const { ui } = singleLedgerShell();
    renderShell(ui);

    const navLinks = Array.from(
      screen.getByRole("navigation").querySelectorAll("a"),
    );
    const labels = navLinks.map((link) => link.textContent);
    expect(labels).toHaveLength(7);
    expect(labels.indexOf("账本设置")).toBe(labels.indexOf("分类与标签") + 1);
    expect(labels.indexOf("家庭")).toBe(labels.indexOf("账本设置") + 1);
    expect(screen.getByRole("link", { name: "账本设置" })).toHaveAttribute(
      "href",
      "/settings/ledger",
    );
  });

  it("WEB-U66：页头只有账本名称，没有本位币的文字", () => {
    const ledger = aLedger({ enabledCurrencies: ["CNY", "USD"] });
    renderShell(
      <AppShell
        user={aUser()}
        ledger={ledger}
        ledgers={[aLedgerItem(ledger)]}
        fellBackToPersonal={false}
      >
        <p>页面内容</p>
      </AppShell>,
    );

    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.queryByText(/本位币/)).not.toBeInTheDocument();
  });

  it("把当前账本交给子组件的客户端组件", () => {
    function ShowLedgerId() {
      const ledger = useCurrentLedger();
      return <p>子组件读到的账本：{ledger.id}</p>;
    }
    const ledger = aLedger();
    renderShell(
      <AppShell
        user={aUser()}
        ledger={ledger}
        ledgers={[aLedgerItem(ledger)]}
        fellBackToPersonal={false}
      >
        <ShowLedgerId />
      </AppShell>,
    );

    expect(
      screen.getByText(`子组件读到的账本：${ledger.id}`),
    ).toBeInTheDocument();
  });
});

describe("页头的账本切换器（F-004 WEB-U30 到 WEB-U32）", () => {
  beforeEach(() => {
    refresh.mockClear();
    vi.mocked(selectCurrentLedger).mockReset();
    // 这些用例的外壳停在家庭账本上：核对取来一致的当前账本，不触发刷新
    vi.mocked(fetchLedgers).mockResolvedValue(
      aLedgerListResponse(aFamilyLedger().id),
    );
  });

  it("账本列表两项时是下拉切换器，家庭账本带“家庭”的标记，选中项是当前账本（F-004 WEB-U30）", async () => {
    const user = userEvent.setup();
    const { ui } = familySwitcherShell();
    renderShell(ui);

    // 选中项是当前的“张家”
    expect(screen.getByText("张家（家庭）")).toBeInTheDocument();
    await user.click(screen.getByRole("combobox"));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "我的账本",
      "张家（家庭）",
    ]);
  });

  it("只有一项时不渲染切换器，和现在一样只显示名称（F-004 WEB-U31）", () => {
    const { ui } = singleLedgerShell();
    renderShell(ui);

    expect(screen.queryByRole("combobox")).not.toBeInTheDocument();
    expect(screen.getByText("我的账本")).toBeInTheDocument();
  });

  it("选中另一个账本：调切换接口一次，成功后刷新页面（F-004 WEB-U32）", async () => {
    const user = userEvent.setup();
    vi.mocked(selectCurrentLedger).mockResolvedValue({
      currentLedgerId: aLedger().id,
    });
    const { ui } = familySwitcherShell();
    renderShell(ui);

    await user.click(screen.getByRole("combobox"));
    await user.click(await screen.findByRole("option", { name: "我的账本" }));

    await waitFor(() => expect(selectCurrentLedger).toHaveBeenCalledTimes(1));
    expect(selectCurrentLedger).toHaveBeenCalledWith(aLedger().id);
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("切换失败时提示，选中项退回当前的“张家”（F-004 WEB-U32）", async () => {
    const user = userEvent.setup();
    vi.mocked(selectCurrentLedger).mockRejectedValue(new Error("连接不上服务"));
    const { ui } = familySwitcherShell();
    renderShell(ui);

    await user.click(screen.getByRole("combobox"));
    await user.click(await screen.findByRole("option", { name: "我的账本" }));

    expect(
      await screen.findByText("切换账本没有成功，请稍后再试"),
    ).toBeInTheDocument();
    await waitFor(() => expect(selectCurrentLedger).toHaveBeenCalledTimes(1));
    // 失败不刷新页面，选中项退回原来的“张家”（看切换器本身显示的文字；
    // 点开过的下拉还挂在文档里，选项的名称不能拿来数个数）
    expect(refresh).not.toHaveBeenCalled();
    await waitFor(() => {
      const selectRoot = screen.getByRole("combobox").closest(".ant-select");
      expect(selectRoot?.textContent).toBe("张家（家庭）");
    });
  });

  it("当前账本变了（多标签、另一台设备上切过）：本页刷新后下拉显示新的当前账本", async () => {
    const personal = aLedger();
    const family = aFamilyLedger();
    const items = [personal, family].map(aLedgerItem);
    const { rerender } = renderShell(
      <AppShell
        user={aUser()}
        ledger={family}
        ledgers={items}
        fellBackToPersonal={false}
      >
        <p>页面内容</p>
      </AppShell>,
    );
    expect(screen.getByText("张家（家庭）")).toBeInTheDocument();

    // 外壳不重新挂载（同一次 render 的 rerender），布局交来的当前账本变了：
    // 切换器跟着换成新的当前账本，不能再显示留在本地状态里的旧选中项
    rerender(
      wrapShell(
        <AppShell
          user={aUser()}
          ledger={personal}
          ledgers={items}
          fellBackToPersonal={false}
        >
          <p>页面内容</p>
        </AppShell>,
      ),
    );

    expect(screen.getByText("我的账本")).toBeInTheDocument();
    expect(screen.queryByText("张家（家庭）")).not.toBeInTheDocument();
  });
});

describe("回退到个人账本时的提示（F-004 WEB-U33）", () => {
  beforeEach(() => {
    refresh.mockClear();
    vi.mocked(selectCurrentLedger).mockReset();
    vi.mocked(selectCurrentLedger).mockResolvedValue({
      currentLedgerId: aLedger().id,
    });
    // 这些用例的外壳停在个人账本上：核对取来一致的当前账本，不触发刷新
    vi.mocked(fetchLedgers).mockResolvedValue(
      aLedgerListResponse(aLedger().id),
    );
  });

  const NOTICE_TEXT = "家庭账本已无法访问，已切换到个人账本";

  function fallbackShell(fellBackToPersonal: boolean): ReactElement {
    const ledger = aLedger();
    return (
      <AppShell
        user={aUser()}
        ledger={ledger}
        ledgers={[aLedgerItem(ledger)]}
        fellBackToPersonal={fellBackToPersonal}
      >
        <p>页面内容</p>
      </AppShell>
    );
  }

  it("属性从假变成真时弹一次提示，并把记住的账本改成个人账本；之后不再是真就不弹（F-004 WEB-U33）", async () => {
    const { rerender } = renderShell(fallbackShell(false));

    // 第一次（假）没有提示
    expect(screen.queryByText(NOTICE_TEXT)).not.toBeInTheDocument();
    expect(selectCurrentLedger).not.toHaveBeenCalled();

    // 变成真（外壳不重新挂载，和真实的应用里被移除的成员停在页面上一样）：
    // 弹一次提示，调一次切换接口，正文是个人账本的标识
    rerender(wrapShell(fallbackShell(true)));
    expect(await screen.findByText(NOTICE_TEXT)).toBeInTheDocument();
    await waitFor(() => expect(selectCurrentLedger).toHaveBeenCalledTimes(1));
    expect(selectCurrentLedger).toHaveBeenCalledWith(aLedger().id);

    // 最后带着假再渲染一次：不再提示（对比渲染前后的提示条数——antd 的
    // message 几秒后会自己关掉，数“恰好一条”会依赖那个时长）
    const noticesBefore = screen.getAllByText(NOTICE_TEXT).length;
    rerender(wrapShell(fallbackShell(false)));
    await waitFor(() =>
      expect(screen.getAllByText(NOTICE_TEXT).length).toBe(noticesBefore),
    );
    expect(selectCurrentLedger).toHaveBeenCalledTimes(1);
  });

  it("把记住的账本改回个人账本失败时不重试、不提示错误，提示还是只有一次", async () => {
    vi.mocked(selectCurrentLedger).mockRejectedValue(new Error("连接不上服务"));
    const { rerender } = renderShell(fallbackShell(false));

    // 提示照常弹一次；接口失败被吞掉，不重试
    rerender(wrapShell(fallbackShell(true)));
    expect(await screen.findByText(NOTICE_TEXT)).toBeInTheDocument();
    await waitFor(() => expect(selectCurrentLedger).toHaveBeenCalledTimes(1));

    // 还是真再渲染一次：不重新调接口，也不新增提示或错误
    rerender(wrapShell(fallbackShell(true)));
    const noticesBefore = screen.getAllByText(NOTICE_TEXT).length;
    await waitFor(() => {
      expect(selectCurrentLedger).toHaveBeenCalledTimes(1);
      expect(screen.getAllByText(NOTICE_TEXT).length).toBe(noticesBefore);
    });
    expect(screen.queryByText("连接不上服务")).not.toBeInTheDocument();
  });

  it("第一次渲染时就是真（用户直接刷新被移除后）也提示一次（F-004 WEB-U33）", async () => {
    renderShell(fallbackShell(true));

    expect(await screen.findByText(NOTICE_TEXT)).toBeInTheDocument();
    await waitFor(() => expect(selectCurrentLedger).toHaveBeenCalledTimes(1));
    expect(selectCurrentLedger).toHaveBeenCalledWith(aLedger().id);
  });
});
