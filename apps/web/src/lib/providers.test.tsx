import { render, screen } from "@testing-library/react";
import { Button, Empty } from "antd";
import { describe, expect, it } from "vitest";
import { Providers } from "./providers";

describe("根布局下的提供者", () => {
  it("组件库的语言是中文", () => {
    // locale 不配默认是英文：Empty 的内置描述会显示成 No data（Task 19 评审轻微 3）
    render(
      <Providers>
        <Empty />
      </Providers>,
    );

    // Empty 的插图里也有一个 <title>暂无数据</title>，所以按“出现即可”断言
    expect(screen.getAllByText("暂无数据").length).toBeGreaterThan(0);
    expect(screen.queryByText("No data")).not.toBeInTheDocument();
  });

  it("两字按钮中间不自动插空格，和单元测试里各自的 ConfigProvider 一致", () => {
    // autoInsertSpace 关掉后生产的 DOM 是“登录”，不是“登 录”；
    // 单测按无空格的名字选按钮才和生产的真实行为一致
    render(
      <Providers>
        <Button>登录</Button>
      </Providers>,
    );

    expect(screen.getByRole("button", { name: "登录" })).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "登 录" }),
    ).not.toBeInTheDocument();
  });
});
