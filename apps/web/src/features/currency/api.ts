import { useQuery, type UseQueryResult } from "@tanstack/react-query";
import { apiClient } from "@/lib/api-client";
import type {
  CurrencyListResponse,
  CurrencyResponse,
  ExchangeRateResponse,
} from "@/lib/api/types.gen";

/** 币种清单的缓存键（设计 4.10）：字典只在发版迁移时变，按 queryKey 合并请求。 */
export const CURRENCIES_QUERY_KEY = ["currencies"] as const;

/**
 * 币种的字典（设计 4.10）：全局 QueryClient 的 staleTime 和 gcTime 都是 0、
 * 没有从 Query 缓存同步读的先例（组件一卸载缓存就没了），所以取到数据时
 * 另存一份模块级的清单，`decimalsOf`、`currencyNameOf` 从它同步读。
 *
 * 这份字典只增不减（币种字典只在发版迁移时变）、进程内有效；服务端渲染时
 * 恒为空、两个助手都回落——所以需要它们的组件都是客户端组件。
 */
let known: ReadonlyMap<string, CurrencyResponse> | null = null;

/**
 * 取币种清单，到手时顺手把模块的字典写好。写在这里（渲染外的取数里）而不在
 * 组件的 useEffect 里：effect 晚一拍——写进字典的那次渲染已经把回落值算进了
 * 组件的规则和文案，之后没人再渲染就一直是回落的提示（真实应用里核出来过：
 * 清单早到手，第一次点保存还是“金额最多 2 位小数”）；写进 queryFn，data 进
 * 缓存的同一次取数就把字典备好了，读到 data 的渲染里 `decimalsOf` 就是清单
 * 的值。
 */
export async function fetchCurrencies(): Promise<CurrencyListResponse> {
  const response = await apiClient.get<CurrencyListResponse>("/currencies");
  known = new Map(response.items.map((currency) => [currency.code, currency]));
  return response;
}

/** 缓存 24 小时地取币种清单（全局 QueryClient 的 staleTime 是 0，这里按查询单独给）；多个组件同时调时按 queryKey 合并请求。 */
export function useCurrencies(): UseQueryResult<CurrencyListResponse, Error> {
  return useQuery({
    queryKey: CURRENCIES_QUERY_KEY,
    queryFn: fetchCurrencies,
    staleTime: 24 * 60 * 60 * 1000,
    gcTime: 24 * 60 * 60 * 1000,
  });
}

/**
 * 币种的小数位（设计 4.10）：清单没到手或没有这个币种时静默回落 2——回落是
 * 兜底不是异常路径（`src/` 里不写 console），2 位是清单里绝大多数币种的值。
 */
export function decimalsOf(code: string): number {
  return known?.get(code)?.decimals ?? 2;
}

/** 币种的名称；清单没到手或没有这个币种时是 undefined，调用方自己决定显示什么。 */
export function currencyNameOf(code: string): string | undefined {
  return known?.get(code)?.name;
}

/** 汇率查询的参数（F-005 设计 4.10）：账本、交易日期和币种对。 */
export interface ExchangeRateQuery {
  ledgerId: string;
  date: string;
  source: string;
  target: string;
}

/** 汇率查询的缓存键（设计 4.10：键含日期和币种对，改日期、换币种对自动重查）。 */
export function exchangeRateQueryKey(q: ExchangeRateQuery): readonly unknown[] {
  return ["exchange-rate", q.ledgerId, q.date, q.source, q.target] as const;
}

/**
 * 按交易日期取一个币种对的汇率（接口契约：GET
 * /ledgers/{ledgerId}/exchange-rates，路径不带 /api/v1 前缀）。取不到时接口
 * 仍返回 200，`basis` 是 NONE、`rate` 和 `rateDate` 为空——表单的正常分支。
 */
export function fetchExchangeRate(
  q: ExchangeRateQuery,
): Promise<ExchangeRateResponse> {
  const params = new URLSearchParams({
    date: q.date,
    source: q.source,
    target: q.target,
  });
  return apiClient.get<ExchangeRateResponse>(
    `/ledgers/${q.ledgerId}/exchange-rates?${params.toString()}`,
  );
}

/** `q` 为 null 时的占位键：查询处于禁用态，不发请求，也不占用真实键的缓存条目。 */
const EXCHANGE_RATE_IDLE_KEY = ["exchange-rate", "idle"] as const;

/**
 * 按日期取汇率（设计 4.10）：键含日期和币种对，同一键 10 分钟内不重发（汇率
 * 一天一更，同表单反复改金额不发新请求）；失败降级为可手填（4.3 节），不重试
 * 轰炸。`q` 为 null 时不查询。
 */
export function useExchangeRate(
  q: ExchangeRateQuery | null,
): UseQueryResult<ExchangeRateResponse, Error> {
  return useQuery({
    queryKey: q ? exchangeRateQueryKey(q) : EXCHANGE_RATE_IDLE_KEY,
    queryFn: () => fetchExchangeRate(q as ExchangeRateQuery),
    enabled: q !== null,
    staleTime: 10 * 60 * 1000,
    gcTime: 10 * 60 * 1000,
    retry: false,
  });
}
