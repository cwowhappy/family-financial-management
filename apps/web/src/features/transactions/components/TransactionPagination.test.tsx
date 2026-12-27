import type { ReactElement } from "react";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { ConfigProvider } from "antd";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { readSearch, type TransactionSearch } from "../search-params";
import { TransactionPagination } from "./TransactionPagination";

// 换页要用 useRouter：换成替身，去了哪里看替身收到了什么地址
const push = vi.hoisted(() => vi.fn());
vi.mock("next/navigation", () => ({
  useRouter: () => ({ push, refresh: vi.fn() }),
}));

/** 测试用的渲染：关掉波纹动效（jsdom 没有伪元素的计算样式）和两字按钮自动加的空格。 */
function renderPagination(ui: ReactElement) {
  return render(
    <ConfigProvider
      wave={{ disabled: true }}
      button={{ autoInsertSpace: false }}
    >
      {ui}
    </ConfigProvider>,
  );
}

/** 造一份当前的条件（地址栏是 /transactions?q=午饭 的形态，日期是补的本月）。 */
function aSearch(
  overrides: Partial<TransactionSearch> = {},
): TransactionSearch {
  return {
    ...readSearch(
      {
        q: "午饭",
        ...(overrides.page !== undefined
          ? { page: String(overrides.page) }
          : {}),
      },
      "2027-01-01",
    ),
    ...overrides,
  };
}

describe("流水列表的分页（WEB-U28）", () => {
  beforeEach(() => {
    push.mockClear();
  });

  it("第 1 页共 2 页：有“下一页”没有“上一页”，点它换到第 2 页、默认日期不写进地址（WEB-U11）", async () => {
    const user = userEvent.setup();
    renderPagination(
      <TransactionPagination
        page={1}
        pageSize={50}
        total={60}
        search={aSearch({ page: 1 })}
      />,
    );

    expect(screen.getByText("第 1 页，共 2 页")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "上一页" }),
    ).not.toBeInTheDocument();
    await user.click(screen.getByRole("button", { name: "下一页" }));
    // 浏览器地址栏显示的是解码后的文字，URLSearchParams 存的是百分号编码
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      "/transactions?q=午饭&page=2",
    );
  });

  it("地址 /transactions?q=午饭&page=2 点“上一页”：条件原样带上、回到第 1 页（page 是 1 不写进地址，WEB-U28、WEB-U21）", async () => {
    const user = userEvent.setup();
    renderPagination(
      <TransactionPagination
        page={2}
        pageSize={50}
        total={60}
        search={aSearch({ page: 2 })}
      />,
    );

    await user.click(screen.getByRole("button", { name: "上一页" }));
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      "/transactions?q=午饭",
    );
  });

  it("提交过的日期和其它条件一起原样带上，只换 page", async () => {
    const user = userEvent.setup();
    renderPagination(
      <TransactionPagination
        page={2}
        pageSize={50}
        total={60}
        search={aSearch({
          page: 2,
          types: ["EXPENSE"],
          from: "2027-01-01",
          to: "2027-01-31",
          defaultDates: false,
        })}
      />,
    );

    await user.click(screen.getByRole("button", { name: "上一页" }));
    // 回到第 1 页时 page 不写进地址；补的本月换成提交过的日期，条件（关键词、类型、日期）原样带上
    expect(decodeURIComponent(push.mock.calls[0][0])).toBe(
      "/transactions?q=午饭&type=EXPENSE&from=2027-01-01&to=2027-01-31",
    );
  });

  it("最后一页只有“上一页”，单独一页时两个按钮都没有（WEB-U11）", () => {
    const view = renderPagination(
      <TransactionPagination
        page={2}
        pageSize={50}
        total={60}
        search={aSearch({ page: 2 })}
      />,
    );
    expect(screen.getByText("第 2 页，共 2 页")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "下一页" }),
    ).not.toBeInTheDocument();

    view.rerender(
      <ConfigProvider
        wave={{ disabled: true }}
        button={{ autoInsertSpace: false }}
      >
        <TransactionPagination
          page={1}
          pageSize={50}
          total={30}
          search={aSearch({ page: 1 })}
        />
      </ConfigProvider>,
    );
    expect(screen.getByText("第 1 页，共 1 页")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "上一页" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "下一页" }),
    ).not.toBeInTheDocument();
    expect(push).not.toHaveBeenCalled();
  });
});
