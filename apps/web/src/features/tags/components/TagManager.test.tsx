import type { ReactElement } from "react";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { CurrentLedgerProvider } from "@/features/app-shell/components/current-ledger";
import { aLedger } from "@/features/app-shell/test-fixtures";
import { createTag, deleteTag, renameTag } from "@/features/categories/api";
import { ApiError } from "@/lib/api-client";
import type { TagListResponse } from "@/lib/api/types.gen";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { aTag, aTagList } from "../test-fixtures";
import { TagManager } from "./TagManager";

// 动作成功后的刷新换成替身：看它有没有被调
const refresh = vi.hoisted(() => vi.fn());

vi.mock("next/navigation", () => ({
  useRouter: () => ({ push: vi.fn(), refresh }),
}));

// 接口在 features/categories/api.ts 里（和分类的写接口在一起），调用一律用替身
vi.mock("@/features/categories/api", () => ({
  createTag: vi.fn(),
  renameTag: vi.fn(),
  deleteTag: vi.fn(),
}));

const LEDGER_ID = "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c4e";

/** WEB-U04 的三份标签。 */
function theTags(): TagListResponse {
  return aTagList(
    aTag({ name: "可报销" }),
    aTag({ id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c81", name: "共同支出" }),
    aTag({ id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c82", name: "房贷" }),
  );
}

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderManager(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      <CurrentLedgerProvider ledger={aLedger()}>{ui}</CurrentLedgerProvider>
    </ConfigProvider>,
  );
}

describe("标签管理", () => {
  beforeEach(() => {
    vi.mocked(createTag).mockReset();
    vi.mocked(renameTag).mockReset();
    vi.mocked(deleteTag).mockReset();
    refresh.mockClear();
  });

  it("WEB-U04：列出标签和计数，每一项有改名和删除，下面有输入框和新增", () => {
    renderManager(<TagManager tags={theTags()} />);

    expect(screen.getByText("可报销")).toBeInTheDocument();
    expect(screen.getByText("共同支出")).toBeInTheDocument();
    expect(screen.getByText("房贷")).toBeInTheDocument();
    expect(screen.getByText("3 / 50")).toBeInTheDocument();
    expect(screen.getAllByRole("button", { name: "改名" })).toHaveLength(3);
    expect(screen.getAllByRole("button", { name: "删除" })).toHaveLength(3);
    expect(screen.getByPlaceholderText("输入新标签的名称")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "新增" })).toBeInTheDocument();
  });

  it("WEB-U05：输入名称点新增后调新增的接口一次，成功后输入框清空并刷新服务端的取数", async () => {
    vi.mocked(createTag).mockResolvedValue(
      aTag({ id: "0197bd5e-7b1c-7eee-9c46-3e9c1a2b3c89", name: "可报销" }),
    );
    renderManager(<TagManager tags={aTagList()} />);
    const user = userEvent.setup();

    await user.type(screen.getByPlaceholderText("输入新标签的名称"), "可报销");
    await user.click(screen.getByRole("button", { name: "新增" }));

    await waitFor(() => expect(createTag).toHaveBeenCalledTimes(1));
    expect(createTag).toHaveBeenCalledWith(LEDGER_ID, { name: "可报销" });
    await waitFor(() =>
      expect(screen.getByPlaceholderText("输入新标签的名称")).toHaveValue(""),
    );
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("WEB-U06：新增重名的标签失败时，接口的说明显示在输入框旁边", async () => {
    vi.mocked(createTag).mockRejectedValue(
      new ApiError("TAG_NAME_DUPLICATE", "已经有同名的标签，换一个名称"),
    );
    renderManager(<TagManager tags={theTags()} />);
    const user = userEvent.setup();

    await user.type(screen.getByPlaceholderText("输入新标签的名称"), "可报销");
    await user.click(screen.getByRole("button", { name: "新增" }));

    const message = await screen.findByText("已经有同名的标签，换一个名称");
    const inputArea = screen
      .getByPlaceholderText("输入新标签的名称")
      .closest(".ant-flex");
    expect(inputArea).toContainElement(message);
    expect(createTag).toHaveBeenCalledTimes(1);
    expect(refresh).not.toHaveBeenCalled();

    // 再改输入框，上一次失败的说明就撤掉（不让它一直留着）
    await user.type(screen.getByPlaceholderText("输入新标签的名称"), "x");
    expect(
      screen.queryByText("已经有同名的标签，换一个名称"),
    ).not.toBeInTheDocument();
  });

  it("WEB-U07：满 50 个标签时显示 50 / 50，输入框禁用并提示上限", () => {
    const items = Array.from({ length: 50 }, (_, index) =>
      aTag({ id: `tag-${index}`, name: `标签${index}` }),
    );
    renderManager(<TagManager tags={{ items } satisfies TagListResponse} />);

    expect(screen.getByText("50 / 50")).toBeInTheDocument();
    expect(screen.getByPlaceholderText("标签最多 50 个")).toBeDisabled();
    expect(screen.getByRole("button", { name: "新增" })).toBeDisabled();
  });

  it("WEB-U08：点改名输入新名称保存后调改名的接口一次，成功后刷新服务端的取数", async () => {
    vi.mocked(renameTag).mockResolvedValue(aTag({ name: "报销中" }));
    renderManager(<TagManager tags={aTagList(aTag({ name: "可报销" }))} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "改名" }));
    const renameInput = screen.getByDisplayValue("可报销");
    await user.clear(renameInput);
    await user.type(renameInput, "报销中");
    await user.click(screen.getByRole("button", { name: "保存" }));

    await waitFor(() => expect(renameTag).toHaveBeenCalledTimes(1));
    expect(renameTag).toHaveBeenCalledWith(LEDGER_ID, aTag().id, {
      name: "报销中",
    });
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });

  it("WEB-U08：改名重名时接口的说明显示在这一项旁边，不刷新", async () => {
    vi.mocked(renameTag).mockRejectedValue(
      new ApiError("TAG_NAME_DUPLICATE", "已经有同名的标签，换一个名称"),
    );
    renderManager(<TagManager tags={aTagList(aTag({ name: "可报销" }))} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "改名" }));
    const renameInput = screen.getByDisplayValue("可报销");
    await user.clear(renameInput);
    await user.type(renameInput, "共同支出");
    await user.click(screen.getByRole("button", { name: "保存" }));

    const message = await screen.findByText("已经有同名的标签，换一个名称");
    // 说明落在这一项里：它和改名中的输入框同在这一行上
    const row = screen.getByDisplayValue("共同支出").closest(".ant-listy-item");
    expect(row).toContainElement(message);
    expect(renameTag).toHaveBeenCalledTimes(1);
    expect(refresh).not.toHaveBeenCalled();
  });

  it("WEB-U09：删除先确认，确认之前不调接口，确认后调删除的接口一次并刷新", async () => {
    vi.mocked(deleteTag).mockResolvedValue(undefined);
    renderManager(<TagManager tags={aTagList(aTag({ name: "可报销" }))} />);
    const user = userEvent.setup();

    await user.click(screen.getByRole("button", { name: "删除" }));
    expect(deleteTag).not.toHaveBeenCalled();

    await user.click(await screen.findByRole("button", { name: "确认删除" }));

    await waitFor(() => expect(deleteTag).toHaveBeenCalledTimes(1));
    expect(deleteTag).toHaveBeenCalledWith(LEDGER_ID, aTag().id);
    await waitFor(() => expect(refresh).toHaveBeenCalledTimes(1));
  });
});
