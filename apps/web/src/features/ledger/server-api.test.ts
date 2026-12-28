// @vitest-environment node
import type { Mock } from "vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { LedgerListResponse } from "@/lib/api/types.gen";
import { currentLedger, currentLedgerId } from "./server-api";

// 服务端取数要读请求的 Cookie，这里把 next/headers 换成替身
const cookies = vi.hoisted(() => vi.fn());
vi.mock("next/headers", () => ({ cookies }));

/** 替身收到的第一笔请求。 */
function sentRequest(fetchMock: Mock<typeof fetch>): string {
  const [call] = fetchMock.mock.calls;
  if (call === undefined || call[0] === undefined) {
    throw new Error("fetch 没有被调用");
  }
  return String(call[0]);
}

/** 造一个账本列表的响应，当前账本是列表里的一项。 */
function aLedgerList(
  overrides: Partial<LedgerListResponse> = {},
): LedgerListResponse {
  return {
    currentLedgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    fellBackToPersonal: false,
    items: [
      {
        id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
        name: "我的账本",
        type: "PERSONAL",
        status: "ACTIVE",
        icon: "wallet",
        baseCurrency: "CNY",
        enabledCurrencies: ["CNY"],
        familyId: null,
        createdAt: "2026-12-27T08:00:00Z",
      },
    ],
    ...overrides,
  };
}

describe("服务端取当前账本的标识", () => {
  beforeEach(() => {
    cookies.mockResolvedValue({ toString: () => "ffm_session=abc" });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    cookies.mockReset();
  });

  it("取账本列表，返回标成当前的那个账本的标识", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        new Response(JSON.stringify(aLedgerList()), { status: 200 }),
      );
    vi.stubGlobal("fetch", fetchMock);

    await expect(currentLedgerId()).resolves.toBe(
      "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
    );

    expect(sentRequest(fetchMock)).toBe("http://api:8080/api/v1/ledgers");
  });

  it("列表里没有当前账本时抛错，不回退到列表的第一项", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify(
          aLedgerList({
            currentLedgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c99",
          }),
        ),
        { status: 200 },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(currentLedgerId()).rejects.toThrow("当前账本");
  });

  it("currentLedger 返回账本列表里标成当前的那一项（页面按它的类型决定有没有“成员”）", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        new Response(JSON.stringify(aLedgerList()), { status: 200 }),
      );
    vi.stubGlobal("fetch", fetchMock);

    const ledger = await currentLedger();
    expect(ledger.id).toBe("0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e");
    expect(ledger.type).toBe("PERSONAL");
    expect(sentRequest(fetchMock)).toBe("http://api:8080/api/v1/ledgers");
  });

  it("currentLedger 在列表里没有当前账本时抛错，不回退到列表的第一项", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify(
          aLedgerList({
            currentLedgerId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c99",
          }),
        ),
        { status: 200 },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(currentLedger()).rejects.toThrow("当前账本");
  });
});
