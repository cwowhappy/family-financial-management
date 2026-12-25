import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach } from "vitest";

// 每个用例结束后清掉渲染出来的组件，用例之间互不影响。
afterEach(() => {
  cleanup();
});
