import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger } from "@/features/app-shell/test-fixtures";
import { ApiError } from "@/lib/api-client";
import type { CategoryResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { mergeCategory } from "../api";
import { aCategory } from "../test-fixtures";
import { MergeForm } from "./MergeForm";

// 路由的跳转换成替身：成功后去了哪里，看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({ useRouter: () => ({ push, refresh }) }));

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ mergeCategory: vi.fn() }));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";
const SALARY_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c71";
const DINE_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c72";
const PET_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c74";
const COFFEE_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c75";
const BEAN_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c78";
const TRAFFIC_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c79";

/**
 * WEB-U16 的分类：咖啡（一级支出）下有 咖啡豆；餐饮、交通（一级支出）；
 * 工资收入（收入）；宠物（已隐藏）。
 */
function theCategories(): CategoryResponse[] {
  return [
    aCategory({
      id: SALARY_ID,
      type: "INCOME",
      name: "工资收入",
      isPreset: true,
    }),
    aCategory({ id: DINE_ID, name: "餐饮", isPreset: true }),
    aCategory({ id: PET_ID, name: "宠物", isPreset: true, status: "HIDDEN" }),
    aCategory({ id: COFFEE_ID, name: "咖啡" }),
    aCategory({ id: BEAN_ID, name: "咖啡豆", parentId: COFFEE_ID }),
    aCategory({ id: TRAFFIC_ID, name: "交通", isPreset: true }),
  ];
}

/** 来源固定是 咖啡。 */
function renderMergeForm() {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>
        <MergeForm
          source={aCategory({ id: COFFEE_ID, name: "咖啡" })}
          categories={theCategories()}
        />
      </CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

describe("合并分类的表单（WEB-U16）", () => {
  beforeEach(() => {
    vi.mocked(mergeCategory).mockReset();
    push.mockClear();
    refresh.mockClear();
  });

  it("WEB-U16：显示来源的名称和合并的提示；目标的选项是同类型、状态正常、不是来源自己和它的下级的分类", async () => {
    const user = userEvent.setup();
    renderMergeForm();

    expect(
      screen.getByText("咖啡名下的流水都会改归目标，咖啡变为已隐藏"),
    ).toBeInTheDocument();

    // 没选目标就提交：客户端拦下，不调接口
    await user.click(screen.getByRole("button", { name: "确认合并" }));
    expect(await screen.findByText("请选择目标分类")).toBeInTheDocument();
    expect(mergeCategory).not.toHaveBeenCalled();

    // 目标里有 餐饮、交通；没有 咖啡豆（下级）、咖啡（自己）、宠物（已隐藏）、工资收入（类型不同）
    await user.click(screen.getByRole("combobox", { name: "目标分类" }));
    const options = await screen.findAllByRole("option");
    expect(options.map((option) => option.textContent)).toEqual([
      "餐饮",
      "交通",
    ]);
  });

  it("WEB-U16：选了目标提交调合并的接口一次，正文 targetId 是选中的，成功后回到分类管理", async () => {
    vi.mocked(mergeCategory).mockResolvedValue(
      aCategory({ id: COFFEE_ID, status: "HIDDEN" }),
    );
    const user = userEvent.setup();
    renderMergeForm();

    await user.click(screen.getByRole("combobox", { name: "目标分类" }));
    await user.click(await screen.findByRole("option", { name: "交通" }));
    await user.click(screen.getByRole("button", { name: "确认合并" }));

    await waitFor(() => expect(mergeCategory).toHaveBeenCalledTimes(1));
    expect(mergeCategory).toHaveBeenCalledWith(LEDGER_ID, COFFEE_ID, {
      targetId: TRAFFIC_ID,
    });
    expect(push).toHaveBeenCalledWith("/settings/categories");
    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it("WEB-U16：目标不合适时接口的说明落在目标下面；不是接口的业务错误时表单上方显示请求没有成功", async () => {
    const user = userEvent.setup();
    renderMergeForm();

    await user.click(screen.getByRole("combobox", { name: "目标分类" }));
    await user.click(await screen.findByRole("option", { name: "交通" }));

    vi.mocked(mergeCategory).mockRejectedValueOnce(
      new ApiError("CAT_MERGE_TARGET_INVALID", "目标不能是来源自己的下级"),
    );
    await user.click(screen.getByRole("button", { name: "确认合并" }));
    const message = await screen.findByText("目标不能是来源自己的下级");
    expect(message.closest(".ant-form-item")).toContainElement(
      screen.getByRole("combobox", { name: "目标分类" }),
    );
    expect(message.closest(".ant-alert")).toBeNull();

    vi.mocked(mergeCategory).mockRejectedValueOnce(
      new TypeError("Failed to fetch"),
    );
    await user.click(screen.getByRole("button", { name: "确认合并" }));
    const fallback = await screen.findByText("请求没有成功");
    expect(fallback.closest(".ant-alert")).toBeInTheDocument();
  });
});
