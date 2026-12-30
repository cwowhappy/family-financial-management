import { act } from "@testing-library/react";

/**
 * 等一个宏任务再断言（F-003 遗留第 7 条收拢的共享写法）：表单的异步校验、
 * 取数后迟到的副作用（如账本核对的一次刷新）都落在微任务之后的宏任务里，
 * `act` 包着让 React 把这一轮的更新落盘，里面的 0 毫秒定时器把宏任务边界
 * 走完。“为什么等”写在调用处。
 */
export async function flushMacrotask(): Promise<void> {
  await act(async () => {
    await new Promise((resolve) => {
      setTimeout(resolve, 0);
    });
  });
}
