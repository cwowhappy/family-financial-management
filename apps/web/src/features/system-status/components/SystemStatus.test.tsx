import { render, screen } from "@testing-library/react";
import { beforeEach, describe, expect, it, vi } from "vitest";
import { fetchHealth } from "../api";
import { SystemStatus } from "./SystemStatus";

// 接口的调用一律用替身，不访问真实的接口服务（测试规范第 3 章第 7 条）
vi.mock("../api", () => ({ fetchHealth: vi.fn() }));

describe("接口服务的状态", () => {
  beforeEach(() => {
    vi.mocked(fetchHealth).mockReset();
  });

  it("接口服务正常：显示正常和版本号", async () => {
    vi.mocked(fetchHealth).mockResolvedValue({
      status: "ok",
      service: "api",
      version: "0.0.1",
    });

    render(<SystemStatus />);

    expect(
      await screen.findByText("接口服务：正常（版本 0.0.1）"),
    ).toBeInTheDocument();
  });

  it("接口服务连不上：显示连接不上，不显示错误的技术细节", async () => {
    vi.mocked(fetchHealth).mockRejectedValue(new TypeError("fetch failed"));

    render(<SystemStatus />);

    expect(await screen.findByText("接口服务：连接不上")).toBeInTheDocument();
    expect(screen.queryByText(/fetch failed/)).not.toBeInTheDocument();
  });
});
