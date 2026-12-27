import { act, renderHook } from "@testing-library/react";
import { describe, expect, it, vi } from "vitest";
import { useFormSubmit } from "./use-form-submit";

/** 测试用的表单值形状（hook 对表单值是泛型的，测试里给个最小的）。 */
interface Values {
  name: string;
}

/**
 * 四个表单（账户、编辑流水、记一笔、转账）共用的提交骨架（设计 5.1、决策 12）。
 * `submit` 在提交期间再被调用直接忽略；成功、失败都复位 `pending`；
 * 错误交给 `onError` 落位，不往外抛。
 */
describe("useFormSubmit（WEB-U17、WEB-U18）", () => {
  it("提交函数没有返回时再调两次 submit：提交函数只被调一次，这期间 pending 是真，返回后是假（WEB-U17）", async () => {
    let resolveSubmit!: () => void;
    const onSubmit = vi.fn(
      () =>
        new Promise<void>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const onError = vi.fn();
    const { result } = renderHook(() =>
      useFormSubmit<Values>({ onSubmit, onError }),
    );

    act(() => {
      result.current.submit({ name: "第一次" });
    });
    expect(result.current.pending).toBe(true);

    // 提交期间再调两次都直接忽略：护栏靠 ref 里的“进行中”标记，
    // 同一个事件循环里连按两次回车时两次都到得了这里
    act(() => {
      result.current.submit({ name: "第二次" });
      result.current.submit({ name: "第三次" });
    });
    expect(onSubmit).toHaveBeenCalledTimes(1);
    expect(onSubmit).toHaveBeenLastCalledWith({ name: "第一次" });
    expect(result.current.pending).toBe(true);

    await act(async () => {
      resolveSubmit();
    });
    expect(result.current.pending).toBe(false);
  });

  it("提交函数正常返回：pending 复位成假，onError 没被调（WEB-U18）", async () => {
    const onSubmit = vi.fn(async () => {});
    const onError = vi.fn();
    const { result } = renderHook(() =>
      useFormSubmit<Values>({ onSubmit, onError }),
    );

    act(() => {
      result.current.submit({ name: "提交" });
    });
    await act(async () => {});

    expect(result.current.pending).toBe(false);
    expect(onError).not.toHaveBeenCalled();
  });

  it("提交函数抛错：pending 也复位成假，错误交给 onError，不往外抛（WEB-U18）", async () => {
    const failure = new Error("提交失败");
    const onSubmit = vi.fn(async () => {
      throw failure;
    });
    const onError = vi.fn();
    const { result } = renderHook(() =>
      useFormSubmit<Values>({ onSubmit, onError }),
    );

    // 这一句要是往外抛，测试本身就会挂：抛错被收进 onError
    act(() => {
      result.current.submit({ name: "提交" });
    });
    await act(async () => {});

    expect(result.current.pending).toBe(false);
    expect(onError).toHaveBeenCalledTimes(1);
    expect(onError).toHaveBeenCalledWith(failure);
  });

  it("提交函数在返回 promise 之前同步抛错：错误交给 onError，pending 复位，之后还能再提交一次（WEB-U18）", async () => {
    const failure = new Error("同步抛出");
    // 返回 Promise 的签名允许同步抛错的实现：护栏必须接住它，不能让异常
    // 冲出 submit（否则标记和 pending 都不复位，表单之后永远提交不了）
    const onSubmit = vi.fn((values: Values): Promise<void> => {
      throw failure;
    });
    const onError = vi.fn();
    const { result } = renderHook(() =>
      useFormSubmit<Values>({ onSubmit, onError }),
    );

    // 这一句要是往外抛，测试本身就会挂：同步抛的错被收进 onError
    act(() => {
      result.current.submit({ name: "第一次" });
    });

    expect(result.current.pending).toBe(false);
    expect(onError).toHaveBeenCalledTimes(1);
    expect(onError).toHaveBeenCalledWith(failure);

    // 护栏没有卡死：换回正常的提交函数，还能再提交一次
    onSubmit.mockImplementation(async () => {});
    act(() => {
      result.current.submit({ name: "第二次" });
    });
    await act(async () => {});

    expect(onSubmit).toHaveBeenCalledTimes(2);
    expect(onError).toHaveBeenCalledTimes(1);
    expect(result.current.pending).toBe(false);
  });

  it("onError 自己同步抛错：那个错照旧从 submit 抛出，pending 也复位，之后还能再提交一次（WEB-U18）", async () => {
    const submitFailure = new Error("同步抛出");
    const onErrorFailure = new Error("落位也抛出");
    const onSubmit = vi.fn((values: Values): Promise<void> => {
      throw submitFailure;
    });
    // 落位函数自己的错是表单的程序错误，hook 不吞掉，但要复位一定执行
    const onError = vi.fn((_error: unknown): void => {
      throw onErrorFailure;
    });
    const { result } = renderHook(() =>
      useFormSubmit<Values>({ onSubmit, onError }),
    );

    expect(() => {
      act(() => {
        result.current.submit({ name: "第一次" });
      });
    }).toThrow(onErrorFailure);
    expect(onError).toHaveBeenCalledWith(submitFailure);

    // 护栏没有卡死：换成不抛错的实现，还能再提交一次
    onSubmit.mockImplementation(async () => {});
    onError.mockImplementation(() => {});
    act(() => {
      result.current.submit({ name: "第二次" });
    });
    await act(async () => {});

    expect(onSubmit).toHaveBeenCalledTimes(2);
    expect(result.current.pending).toBe(false);
  });
});
