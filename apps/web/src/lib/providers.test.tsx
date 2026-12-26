import { render, screen } from "@testing-library/react";
import { Empty } from "antd";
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
});
