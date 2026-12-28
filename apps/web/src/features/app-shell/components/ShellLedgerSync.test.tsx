import { render, waitFor } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { fetchLedgers } from "@/features/ledger/api";
import type { LedgerListResponse, LedgerResponse } from "@/lib/api/types.gen";
import { aFamilyLedger, aLedger } from "@/features/app-shell/test-fixtures";
import { CurrentLedgerProvider } from "./current-ledger";
import { ShellLedgerSync } from "./ShellLedgerSync";

// 导航信号换成替身：pathname、searchParams 存在可变的变量里，重渲染时改它来模拟
// 下一次导航；useRouter 的替身每次返回同一个对象（和真实的 Next 一样，不然
// effect 会因为依赖变了而每次渲染都重跑）
const refresh = vi.hoisted(() => vi.fn());
const router = vi.hoisted(() => ({ refresh }));
const currentPathname = vi.hoisted(() => ({ current: "/transactions" }));
const currentSearchParams = vi.hoisted(() => ({
  current: new URLSearchParams(),
}));

vi.mock("next/navigation", () => ({
  useRouter: () => router,
  usePathname: () => currentPathname.current,
  useSearchParams: () => currentSearchParams.current,
}));

// 客户端取账本列表换成替身，断言取数和比较的行为（和 selectCurrentLedger 一个模块）
vi.mock("@/features/ledger/api", () => ({
  fetchLedgers: vi.fn(),
  selectCurrentLedger: vi.fn(),
}));

/** 造一个账本列表响应：两项，当前的账本由调用处指定。 */
function aLedgerList(currentLedgerId: string): LedgerListResponse {
  return {
    currentLedgerId,
    fellBackToPersonal: false,
    items: [aLedger(), aFamilyLedger()],
  };
}

/** 被测的整棵树：真的提供者包住（组件从上下文读当前账本）。 */
function renderSync(ledger: LedgerResponse) {
  return render(
    <CurrentLedgerProvider ledger={ledger}>
      <ShellLedgerSync />
    </CurrentLedgerProvider>,
  );
}

/** 等可能迟到的比较和刷新做完（取数是异步的，一致时没有任何可等的调用）。 */
function settle() {
  return new Promise((resolve) => setTimeout(resolve, 20));
}

describe("站内导航后的账本核对（F-004 WEB-U46）", () => {
  beforeEach(() => {
    refresh.mockClear();
    currentPathname.current = "/transactions";
    currentSearchParams.current = new URLSearchParams();
    vi.mocked(fetchLedgers).mockReset();
  });

  it("取来的当前账本和上下文不一致时调一次 refresh，外壳刷新成一致之后不再调，组件不渲染任何内容（F-004 WEB-U46）", async () => {
    // 被移除的成员的场景：外壳上下文还停在家庭账本，取来的是回退后的个人账本
    vi.mocked(fetchLedgers).mockResolvedValue(aLedgerList(aLedger().id));
    const { container, rerender } = renderSync(aFamilyLedger());
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
    // 不渲染任何内容
    expect(container).toBeEmptyDOMElement();

    // 外壳刷新之后上下文也换成个人账本：再核一次，一致，不再调
    rerender(
      <CurrentLedgerProvider ledger={aLedger()}>
        <ShellLedgerSync />
      </CurrentLedgerProvider>,
    );
    await waitFor(() => expect(fetchLedgers).toHaveBeenCalledTimes(2));
    await settle();
    expect(refresh).toHaveBeenCalledTimes(1);
    expect(fetchLedgers).toHaveBeenCalledTimes(2);
    expect(container).toBeEmptyDOMElement();
  });

  it("取来的和上下文里的一致时不调 refresh，一次导航只取一次（F-004 WEB-U46）", async () => {
    vi.mocked(fetchLedgers).mockResolvedValue(aLedgerList(aLedger().id));
    renderSync(aLedger());

    await waitFor(() => expect(fetchLedgers).toHaveBeenCalledTimes(1));
    // 等比较做完（一致，什么都不做）：给可能迟到的刷新留一个宏任务周期再断言
    await settle();
    expect(fetchLedgers).toHaveBeenCalledTimes(1);
    expect(refresh).not.toHaveBeenCalled();
  });

  it("刷新之后取来的还是不一致时不再调第二次，不循环（F-004 WEB-U46）", async () => {
    vi.mocked(fetchLedgers).mockResolvedValue(aLedgerList(aLedger().id));
    const { rerender } = renderSync(aFamilyLedger());
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));

    // 下一次导航再核：取来的还是个人账本，上下文还停在家庭账本——不再调第二次
    currentPathname.current = "/accounts";
    rerender(
      <CurrentLedgerProvider ledger={aFamilyLedger()}>
        <ShellLedgerSync />
      </CurrentLedgerProvider>,
    );
    await waitFor(() => expect(fetchLedgers).toHaveBeenCalledTimes(2));
    await settle();
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("只改查询串的导航（路径不变）也再核一次（F-004 WEB-U46）", async () => {
    vi.mocked(fetchLedgers).mockResolvedValue(aLedgerList(aLedger().id));
    const { rerender } = renderSync(aLedger());
    await waitFor(() => expect(fetchLedgers).toHaveBeenCalledTimes(1));
    await settle();
    expect(refresh).not.toHaveBeenCalled();

    // 流水页点“查询”：路径还是 /transactions，查询串变了；这时成员被移除，取来的是个人账本
    currentSearchParams.current = new URLSearchParams("q=%E5%8D%88%E9%A5%AD");
    rerender(
      <CurrentLedgerProvider ledger={aFamilyLedger()}>
        <ShellLedgerSync />
      </CurrentLedgerProvider>,
    );
    await waitFor(() => expect(fetchLedgers).toHaveBeenCalledTimes(2));
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("取数失败时什么都不做、不抛，下一次导航再核（F-004 WEB-U46）", async () => {
    vi.mocked(fetchLedgers).mockRejectedValueOnce(new Error("网络不通"));
    renderSync(aLedger());
    await waitFor(() => expect(fetchLedgers).toHaveBeenCalledTimes(1));
    await settle();
    expect(refresh).not.toHaveBeenCalled();
  });

  it("上一次导航的取数晚到时，不按过期的结果刷新（F-004 WEB-U46）", async () => {
    // 第一次导航的取数挂着不回；成员被移除后它回来时会是“个人账本”的旧结果
    let resolveStale: (value: LedgerListResponse) => void = () => undefined;
    vi.mocked(fetchLedgers)
      .mockImplementationOnce(
        () =>
          new Promise<LedgerListResponse>((resolve) => {
            resolveStale = resolve;
          }),
      )
      // 第二次导航（外壳已经刷新成个人账本）的取数是一致的
      .mockResolvedValueOnce(aLedgerList(aLedger().id));
    const { rerender } = renderSync(aFamilyLedger());
    currentPathname.current = "/accounts";
    rerender(
      <CurrentLedgerProvider ledger={aLedger()}>
        <ShellLedgerSync />
      </CurrentLedgerProvider>,
    );
    await waitFor(() => expect(fetchLedgers).toHaveBeenCalledTimes(2));
    await settle();
    // 晚到的旧结果回来：它那一次导航已经过去，不能再触发刷新
    resolveStale(aLedgerList(aLedger().id));
    await settle();
    expect(refresh).not.toHaveBeenCalled();
  });
});
