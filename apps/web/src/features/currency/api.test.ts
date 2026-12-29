import {
  QueryClient,
  QueryClientProvider,
  type UseQueryResult,
} from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { createElement, type ReactElement } from "react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import type { CurrencyListResponse } from "@/lib/api/types.gen";

// 接口的调用一律用替身（测试规范第 3 章第 7 条）：替身在 apiClient 这一层，
// fetchCurrencies、useCurrencies、decimalsOf、currencyNameOf 都用真的——
// 钉的正是“取到清单后同步助手读得到”这件事本身
vi.mock("@/lib/api-client", () => ({ apiClient: { get: vi.fn() } }));

async function importCurrencyApi() {
  return await import("./api");
}

/** 造一份币种清单（接口契约：GET /currencies 的响应）。 */
function aCurrencyList(): CurrencyListResponse {
  return {
    items: [
      {
        code: "CNY",
        name: "人民币",
        numericCode: "156",
        decimals: 2,
        symbol: "¥",
      },
      {
        code: "JPY",
        name: "日元",
        numericCode: "392",
        decimals: 0,
        symbol: "¥",
      },
      {
        code: "USD",
        name: "美元",
        numericCode: "840",
        decimals: 2,
        symbol: "$",
      },
    ],
  };
}

/** 探针组件：调 useCurrencies，数据到手后页面上出现 loaded（清单本身没有可显示的东西）。 */
function Probe({
  useCurrencies: useCurrenciesHook,
}: {
  useCurrencies: () => UseQueryResult<CurrencyListResponse, Error>;
}): ReactElement {
  const query = useCurrenciesHook();
  return createElement("span", null, query.data ? "loaded" : "loading");
}

function renderProbe(
  useCurrencies: () => UseQueryResult<CurrencyListResponse, Error>,
) {
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  return render(
    createElement(
      QueryClientProvider,
      { client: queryClient },
      createElement(Probe, { useCurrencies }),
    ),
  );
}

describe("币种清单的缓存和同步助手", () => {
  beforeEach(() => {
    // 模块级的币种字典是进程内的状态：重置模块注册表，每个用例拿到干净的实例
    // （vi.mock 的替身注册不受影响，apiClient 的 get 重新生成成新的 vi.fn()）
    vi.resetModules();
  });

  it("清单没取到之前：小数位回落 2、币种名是 undefined", async () => {
    const { decimalsOf, currencyNameOf } = await importCurrencyApi();

    expect(decimalsOf("JPY")).toBe(2);
    expect(currencyNameOf("JPY")).toBeUndefined();
  });

  it("useCurrencies 取到清单后：小数位和币种名照清单读、清单外的回落，请求路径是 /currencies", async () => {
    const { apiClient } = await import("@/lib/api-client");
    vi.mocked(apiClient.get).mockResolvedValue(aCurrencyList());
    const { useCurrencies, decimalsOf, currencyNameOf } =
      await importCurrencyApi();
    renderProbe(useCurrencies);

    expect(await screen.findByText("loaded")).toBeInTheDocument();
    expect(apiClient.get).toHaveBeenCalledWith("/currencies");
    expect(decimalsOf("JPY")).toBe(0);
    expect(currencyNameOf("JPY")).toBe("日元");
    expect(decimalsOf("CNY")).toBe(2);
    // 清单外的币种回落 2、名字 undefined（兜底不是异常路径）
    expect(decimalsOf("XXX")).toBe(2);
    expect(currencyNameOf("XXX")).toBeUndefined();
  });
});
