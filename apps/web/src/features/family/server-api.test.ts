// @vitest-environment node
import type { Mock } from "vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { FamilyResponse } from "@/lib/api/types.gen";
import { aFamily, aMembership, anInvitation } from "./test-fixtures";
import {
  getActiveInvitation,
  getCurrentFamily,
  listMemberProfiles,
  listMemberships,
} from "./server-api";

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

/** 接口 404 的错误正文（接口设计 5.1：没有家庭的“当前家庭”是这个码）。 */
function aNotFound(): Response {
  return new Response(
    JSON.stringify({
      code: "NOT_FOUND",
      message: "还没有加入任何家庭",
      details: [],
      requestId: null,
    }),
    { status: 404 },
  );
}

describe("服务端取当前家庭", () => {
  beforeEach(() => {
    cookies.mockResolvedValue({ toString: () => "ffm_session=abc" });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    cookies.mockReset();
  });

  it("返回接口给的家庭", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const family: FamilyResponse = aFamily();
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(new Response(JSON.stringify(family), { status: 200 }));
    vi.stubGlobal("fetch", fetchMock);

    await expect(getCurrentFamily()).resolves.toEqual(family);
    expect(sentRequest(fetchMock)).toBe(
      "http://api:8080/api/v1/families/current",
    );
  });

  it("还没有家庭时接口是 404（错误码 NOT_FOUND）：返回空，不抛（设计 4.9）", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(aNotFound());
    vi.stubGlobal("fetch", fetchMock);

    await expect(getCurrentFamily()).resolves.toBeNull();
  });

  it("其它的错误不吞，照旧抛给错误边界", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          code: "UNEXPECTED",
          message: "服务暂时不可用",
          details: [],
          requestId: null,
        }),
        { status: 500 },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(getCurrentFamily()).rejects.toThrow("服务暂时不可用");
  });
});

describe("服务端取成员档案的列表", () => {
  beforeEach(() => {
    cookies.mockResolvedValue({ toString: () => "ffm_session=abc" });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    cookies.mockReset();
  });

  it("返回接口给的档案列表，带 includeArchived=true 时连已归档的一起取", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          items: [
            {
              id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71",
              name: "张三",
              relationship: "SELF",
              birthDate: null,
              status: "ACTIVE",
              member: null,
              createdAt: "2026-12-27T08:00:00Z",
              updatedAt: "2026-12-27T08:00:00Z",
            },
          ],
        }),
        { status: 200 },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    const profiles = await listMemberProfiles(true);
    expect(profiles).toHaveLength(1);
    expect(profiles[0]?.name).toBe("张三");
    expect(sentRequest(fetchMock)).toBe(
      "http://api:8080/api/v1/families/current/member-profiles?includeArchived=true",
    );
  });

  it("还没有家庭时接口是 404：返回空列表，不抛；请求不带 includeArchived（服务端的缺省就是假）", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(aNotFound());
    vi.stubGlobal("fetch", fetchMock);

    await expect(listMemberProfiles(false)).resolves.toEqual([]);
    expect(sentRequest(fetchMock)).toBe(
      "http://api:8080/api/v1/families/current/member-profiles",
    );
  });
});

describe("服务端取成员列表", () => {
  beforeEach(() => {
    cookies.mockResolvedValue({ toString: () => "ffm_session=abc" });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    cookies.mockReset();
  });

  it("返回接口给的成员列表，请求打到成员列表的接口", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const memberships = [aMembership(), aMembership({ role: "MEMBER" })];
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        new Response(JSON.stringify({ items: memberships }), { status: 200 }),
      );
    vi.stubGlobal("fetch", fetchMock);

    const items = await listMemberships();
    expect(items).toHaveLength(2);
    expect(items[0]?.username).toBe("alice");
    expect(sentRequest(fetchMock)).toBe(
      "http://api:8080/api/v1/families/current/memberships",
    );
  });

  it("还没有家庭时接口是 404：返回空列表，不抛", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(aNotFound());
    vi.stubGlobal("fetch", fetchMock);

    await expect(listMemberships()).resolves.toEqual([]);
  });
});

describe("服务端取当前的有效邀请", () => {
  beforeEach(() => {
    cookies.mockResolvedValue({ toString: () => "ffm_session=abc" });
  });

  afterEach(() => {
    vi.unstubAllGlobals();
    vi.unstubAllEnvs();
    cookies.mockReset();
  });

  it("返回接口给的有效邀请", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const invitation = anInvitation();
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValue(
        new Response(JSON.stringify(invitation), { status: 200 }),
      );
    vi.stubGlobal("fetch", fetchMock);

    await expect(getActiveInvitation()).resolves.toEqual(invitation);
    expect(sentRequest(fetchMock)).toBe(
      "http://api:8080/api/v1/families/current/invitations/active",
    );
  });

  it("没有有效邀请时接口是 404（设计 4.3：管理员另取，没有当作没有邀请）：返回空，不抛", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(aNotFound());
    vi.stubGlobal("fetch", fetchMock);

    await expect(getActiveInvitation()).resolves.toBeNull();
  });

  it("其它的错误不吞，照旧抛给错误边界", async () => {
    vi.stubEnv("API_INTERNAL_URL", "http://api:8080");
    const fetchMock = vi.fn<typeof fetch>().mockResolvedValue(
      new Response(
        JSON.stringify({
          code: "UNEXPECTED",
          message: "服务暂时不可用",
          details: [],
          requestId: null,
        }),
        { status: 500 },
      ),
    );
    vi.stubGlobal("fetch", fetchMock);

    await expect(getActiveInvitation()).rejects.toThrow("服务暂时不可用");
  });
});
