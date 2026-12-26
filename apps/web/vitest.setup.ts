import "@testing-library/jest-dom/vitest";
import { cleanup } from "@testing-library/react";
import { afterEach } from "vitest";

// Ant Design 的组件在 jsdom 里要用 window.matchMedia（响应式断点），jsdom 没有，
// 补一个最小实现：不匹配任何断点，监听都是空操作。
if (typeof window !== "undefined") {
  window.matchMedia = (query: string): MediaQueryList => ({
    matches: false,
    media: query,
    onchange: null,
    addListener: () => {},
    removeListener: () => {},
    addEventListener: () => {},
    removeEventListener: () => {},
    dispatchEvent: () => false,
  });
}

// antd 的下拉菜单（rc-trigger → @rc-component/resize-observer）在 jsdom 里要用
// window.ResizeObserver，jsdom 没有，补一个最小的替身：注册的回调不会被触发，
// 测不到尺寸变化，测试里也用不上。
if (
  typeof window !== "undefined" &&
  typeof window.ResizeObserver === "undefined"
) {
  class ResizeObserverStub {
    observe(): void {}
    unobserve(): void {}
    disconnect(): void {}
  }
  window.ResizeObserver =
    ResizeObserverStub as unknown as typeof ResizeObserver;
}

// 每个用例结束后清掉渲染出来的组件，用例之间互不影响。
afterEach(() => {
  cleanup();
});
