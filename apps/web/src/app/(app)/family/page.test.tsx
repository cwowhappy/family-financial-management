import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { App as AntdApp, ConfigProvider } from "antd";
import { aUser } from "@/features/app-shell/test-fixtures";
import { leaveFamily } from "@/features/family/api";
import { selectCurrentLedger } from "@/features/ledger/api";
import type { LedgerListResponse } from "@/lib/api/types.gen";
import {
  aFamily,
  aMemberProfile,
  aMembership,
} from "@/features/family/test-fixtures";
import { beforeEach, describe, expect, it, vi } from "vitest";
import FamilyPage from "./page";

// 表单和动作的跳转换成替身（这里不测跳转）
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh, replace: vi.fn() }),
}));

// 登录态和服务端取数换成替身，不隔着调用链去 mock fetch（测试规范第 3 章第 7 条）
const requireUser = vi.hoisted(() => vi.fn());
const getCurrentFamily = vi.hoisted(() => vi.fn());
const listMemberships = vi.hoisted(() => vi.fn());
const listMemberProfiles = vi.hoisted(() => vi.fn());
const getActiveInvitation = vi.hoisted(() => vi.fn());
const getCurrentLedgers = vi.hoisted(() => vi.fn());
vi.mock("@/lib/auth", () => ({ requireUser }));
vi.mock("@/features/family/server-api", () => ({
  getCurrentFamily,
  listMemberships,
  listMemberProfiles,
  getActiveInvitation,
}));
vi.mock("@/features/ledger/server-api", () => ({ getCurrentLedgers }));
// 页面把个人账本的 id 和本人成员关系的 id 交给子组件（评审重要 2 的接线）：
// 退出组件调 leaveFamily 和 selectCurrentLedger、转让表单的候选来自成员列表，
// 这两个客户端调用也换成替身（替身模块照 LeaveFamilyButton.test.tsx 的写法，
// 断言用导入绑定上的 vi.mocked）
vi.mock("@/features/family/api", () => ({ leaveFamily: vi.fn() }));
vi.mock("@/features/ledger/api", () => ({ selectCurrentLedger: vi.fn() }));

const PERSONAL_LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4d";
const FAMILY_LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4f";

const theLedgers = (): LedgerListResponse => ({
  currentLedgerId: FAMILY_LEDGER_ID,
  fellBackToPersonal: false,
  // 家庭账本故意排在前面：页面找个人账本要按 type 找，取了第一项就会拿到
  // 家庭账本的 id（评审重要 2 的夹具口径）
  items: [
    {
      id: FAMILY_LEDGER_ID,
      name: "张家",
      type: "FAMILY",
      status: "ACTIVE",
      icon: "default",
      baseCurrency: "CNY",
      enabledCurrencies: ["CNY"],
      familyId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c60",
      createdAt: "2026-12-27T08:00:00Z",
    },
    {
      id: PERSONAL_LEDGER_ID,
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
});

/** WEB-U08、WEB-U09 的两份成员：管理员本人（张三）和成员 李四。 */
function theMemberships() {
  return [
    aMembership(),
    aMembership({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72",
      userId: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e",
      username: "li",
      nickname: "小李",
      profile: { id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c73", name: "李四" },
      role: "MEMBER",
      joinMethod: "INVITED",
    }),
  ];
}

/** WEB-U08 的三份档案：张三（正常）、小张（正常）、老张（已归档）。 */
function theProfiles() {
  return [
    aMemberProfile({ name: "张三" }),
    aMemberProfile({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74",
      name: "小张",
      relationship: "CHILD",
    }),
    aMemberProfile({
      id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75",
      name: "老张",
      relationship: "PARENT",
      status: "ARCHIVED",
    }),
  ];
}

/** “成员”那一张卡片（成员的姓名和档案的姓名可能同名，断言要圈在成员卡里）。 */
function memberCard(): HTMLElement {
  const title = screen.getByText("成员", { selector: ".ant-card-head-title" });
  return title.closest(".ant-card") as HTMLElement;
}

/** “家庭信息”那一张卡片（成员档案的行上也有“编辑”，断言要圈在信息卡里）。 */
function infoCard(): HTMLElement {
  const title = screen.getByText("家庭信息", {
    selector: ".ant-card-head-title",
  });
  return title.closest(".ant-card") as HTMLElement;
}

/** 家庭页是服务端的异步组件：先取回它渲染的结果再渲染。 */
async function renderPage() {
  const ui = await FamilyPage();
  render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <AntdApp>{ui}</AntdApp>
    </ConfigProvider>,
  );
}

describe("家庭页", () => {
  beforeEach(() => {
    requireUser.mockReset();
    getCurrentFamily.mockReset();
    listMemberships.mockReset();
    listMemberProfiles.mockReset();
    getActiveInvitation.mockReset();
    getCurrentLedgers.mockReset();
    vi.mocked(leaveFamily).mockReset();
    vi.mocked(selectCurrentLedger).mockReset();
    push.mockClear();
    refresh.mockClear();
  });
  it("没有家庭的用户看到“创建家庭”“凭邀请码加入”两张卡片，没有“有家庭”的各块（WEB-U02）", async () => {
    requireUser.mockResolvedValue(aUser());
    getCurrentFamily.mockResolvedValue(null);
    await renderPage();

    expect(requireUser).toHaveBeenCalledTimes(1);
    // 先要求已登录，再去取当前家庭（WEB-U43 的入口在这里）
    expect(requireUser.mock.invocationCallOrder[0]).toBeLessThan(
      getCurrentFamily.mock.invocationCallOrder[0] ?? Number.MAX_SAFE_INTEGER,
    );
    expect(screen.getByText("创建家庭")).toBeInTheDocument();
    expect(screen.getByText("凭邀请码加入")).toBeInTheDocument();
    expect(screen.getByLabelText("家庭名称")).toBeInTheDocument();
    expect(screen.getByLabelText("邀请码")).toBeInTheDocument();
    // 没有家庭信息、成员、邀请、成员档案、退出这些块
    expect(screen.queryByText("张家")).not.toBeInTheDocument();
    expect(screen.queryByText(/我是(管理员|成员)/)).not.toBeInTheDocument();
    // 没有家庭的形态不取成员、档案、邀请和账本列表之外的东西
    expect(listMemberships).not.toHaveBeenCalled();
    expect(listMemberProfiles).not.toHaveBeenCalled();
    expect(getActiveInvitation).not.toHaveBeenCalled();
  });

  it("有家庭的成员看到四块：家庭信息（没有“编辑”）、成员（没有“移除”）、成员档案（含已归档一栏）、退出家庭；没有“邀请”（WEB-U08）", async () => {
    requireUser.mockResolvedValue(aUser());
    getCurrentFamily.mockResolvedValue(
      aFamily({ myRole: "MEMBER", memberCount: 2, profileCount: 3 }),
    );
    listMemberships.mockResolvedValue(theMemberships());
    listMemberProfiles.mockResolvedValue(theProfiles());
    getCurrentLedgers.mockResolvedValue(theLedgers());
    await renderPage();

    // 家庭信息：头像、名称、“我是成员”、计数，没有“编辑”
    expect(screen.getByRole("img", { name: "team" })).toBeInTheDocument();
    expect(screen.getByText("张家")).toBeInTheDocument();
    expect(screen.getByText("我是成员")).toBeInTheDocument();
    expect(screen.getByText("成员 2 / 10")).toBeInTheDocument();
    expect(screen.getByText("档案 3 / 20")).toBeInTheDocument();
    expect(
      within(infoCard()).queryByRole("button", { name: "编辑" }),
    ).not.toBeInTheDocument();
    // “成员”和“成员档案”两张卡片带可访问名（端到端按角色选卡片，
    // F-004 遗留第 17 条：不再靠 antd 内部的标题类名区分）
    expect(screen.getByRole("group", { name: "成员" })).toBeInTheDocument();
    expect(
      screen.getByRole("group", { name: "成员档案" }),
    ).toBeInTheDocument();
    // 成员：两行（张三 和档案同名，断言圈在成员卡里），没有“移除”
    expect(within(memberCard()).getByText("张三")).toBeInTheDocument();
    expect(within(memberCard()).getByText("李四")).toBeInTheDocument();
    expect(
      within(memberCard()).queryByRole("button", { name: "移除" }),
    ).not.toBeInTheDocument();
    // 没有邀请这一块；成员的取数里也没有邀请
    expect(
      screen.queryByText("邀请", { selector: ".ant-card-head-title" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "生成邀请" }),
    ).not.toBeInTheDocument();
    expect(getActiveInvitation).not.toHaveBeenCalled();
    // 没有家庭的旧用例里那条反向断言：加入表单不混进有家庭的形态
    expect(screen.queryByLabelText("邀请码")).not.toBeInTheDocument();
    // 成员档案：正常的两行有“归档”，已归档一栏折着；上方有“新增档案”
    expect(screen.getAllByRole("button", { name: "归档" })).toHaveLength(2);
    expect(screen.getByText(/已归档（1）/)).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "新增档案" }),
    ).toBeInTheDocument();
    // 最下面是“退出家庭”，没有管理员的东西
    expect(
      screen.getByRole("button", { name: "退出家庭" }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "确认解散" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "确认转让" }),
    ).not.toBeInTheDocument();
    // 档案列表带 includeArchived=true 取（含已归档的）
    expect(listMemberProfiles).toHaveBeenCalledWith(true);
  });

  it("有家庭的管理员看到五块：家庭信息（有“编辑”）、成员（成员行上有“移除”）、邀请（没有邀请码）、成员档案、转让与解散；没有“退出家庭”、写明要先转让（WEB-U09、WEB-U18）", async () => {
    requireUser.mockResolvedValue(aUser());
    getCurrentFamily.mockResolvedValue(
      aFamily({ memberCount: 2, profileCount: 3 }),
    );
    listMemberships.mockResolvedValue(theMemberships());
    listMemberProfiles.mockResolvedValue(theProfiles());
    getCurrentLedgers.mockResolvedValue(theLedgers());
    // GET …/invitations/active 是 404：当作没有邀请（页面按 myRole 是 ADMIN 另取）
    getActiveInvitation.mockResolvedValue(null);
    await renderPage();

    // 家庭信息：管理员有“编辑”
    expect(screen.getByText("我是管理员")).toBeInTheDocument();
    expect(
      within(infoCard()).getByRole("button", { name: "编辑" }),
    ).toBeInTheDocument();
    // 成员：李四 那一行有“移除”，管理员那一行没有
    expect(screen.getAllByRole("button", { name: "移除" })).toHaveLength(1);
    // 邀请：说明文字和“生成邀请”，没有邀请码
    expect(
      screen.getByText("邀请", { selector: ".ant-card-head-title" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "生成邀请" }),
    ).toBeInTheDocument();
    expect(screen.queryByText("ABCD-EFGH")).not.toBeInTheDocument();
    expect(getActiveInvitation).toHaveBeenCalledTimes(1);
    // 成员档案照常
    expect(
      screen.getByRole("button", { name: "新增档案" }),
    ).toBeInTheDocument();
    // 没有“退出家庭”；有转让和解散
    expect(
      screen.queryByRole("button", { name: "退出家庭" }),
    ).not.toBeInTheDocument();
    expect(screen.getByText(/管理员要先转让/)).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "确认转让" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "确认解散" }),
    ).toBeInTheDocument();
    // 有家庭的旧用例里那条反向断言：加入表单不混进有家庭的形态
    expect(screen.queryByLabelText("邀请码")).not.toBeInTheDocument();
  });

  it("成员点“退出家庭”并确认：切回的是账本列表里 type 为 PERSONAL 的那一项，不是列表第一项（WEB-U17 的接线，评审重要 2）", async () => {
    const user = userEvent.setup();
    requireUser.mockResolvedValue(aUser());
    getCurrentFamily.mockResolvedValue(aFamily({ myRole: "MEMBER" }));
    listMemberships.mockResolvedValue(theMemberships());
    listMemberProfiles.mockResolvedValue(theProfiles());
    getCurrentLedgers.mockResolvedValue(theLedgers());
    vi.mocked(leaveFamily).mockResolvedValue(undefined);
    vi.mocked(selectCurrentLedger).mockResolvedValue({
      currentLedgerId: PERSONAL_LEDGER_ID,
    });
    await renderPage();

    await user.click(screen.getByRole("button", { name: "退出家庭" }));
    await user.click(await screen.findByRole("button", { name: "确认退出" }));

    await waitFor(() => expect(leaveFamily).toHaveBeenCalledTimes(1));
    // 夹具里家庭账本排在前面：这里收到的必须是 PERSONAL 那一项的 id
    await waitFor(() =>
      expect(vi.mocked(selectCurrentLedger)).toHaveBeenCalledWith(
        PERSONAL_LEDGER_ID,
      ),
    );
  });

  it("管理员点开“新管理员”的下拉：候选里没有自己（WEB-U16 的接线，评审重要 2）", async () => {
    const user = userEvent.setup();
    requireUser.mockResolvedValue(aUser());
    getCurrentFamily.mockResolvedValue(
      aFamily({ memberCount: 2, profileCount: 3 }),
    );
    listMemberships.mockResolvedValue(theMemberships());
    listMemberProfiles.mockResolvedValue(theProfiles());
    getCurrentLedgers.mockResolvedValue(theLedgers());
    getActiveInvitation.mockResolvedValue(null);
    await renderPage();

    await user.click(screen.getByRole("combobox", { name: "新管理员" }));

    // 候选只有 李四：本人（myMembershipId 那一项）不在选项里
    const options = await screen.findAllByRole("option");
    expect(options).toHaveLength(1);
    expect(options[0]).toHaveTextContent("小李（li）");
    expect(options[0].textContent).not.toContain("爱丽丝");
  });

  it("没登录时登录检查把人转走，取数不会先于它发出（WEB-U43：转到 /login?next=/family 由 lib/auth 的用例锁着）", async () => {
    // redirect() 在 Next.js 里靠抛出特殊的错误终止渲染（和 layout.test.tsx 一样）
    requireUser.mockImplementation(() => {
      throw new Error("NEXT_REDIRECT:/login?next=%2Ffamily");
    });

    await expect(FamilyPage()).rejects.toThrow("NEXT_REDIRECT");
    expect(requireUser).toHaveBeenCalledTimes(1);
    expect(getCurrentFamily).not.toHaveBeenCalled();
  });
});
