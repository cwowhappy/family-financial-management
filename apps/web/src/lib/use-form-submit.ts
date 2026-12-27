"use client";

import { useRef, useState } from "react";

/**
 * 表单提交的公共骨架（设计 5.1、决策 12）：账户、编辑流水、记一笔、转账
 * 四个表单（和后面 F-003 新加的表单）都用它，不再各抄一份 `pending` 加
 * `try/catch` 的骨架。
 *
 * `submit` 在提交期间再被调用（输入框里按回车、连点）直接忽略——护栏放在
 * 提交函数上而不是按钮上，因为回车不经过按钮；标记用 `useRef`，`useState`
 * 的值在同一个事件循环里来不及更新，连按两次回车时两次 `onFinish` 看到的
 * 都还是“没在提交”。`onSubmit` 返回或抛错之后都把标记和 `pending` 复位；
 * 错误交给 `onError` 落位，不往外抛。
 */
export function useFormSubmit<Values>(options: {
  /** 只管发请求和成功之后的事（跳转、刷新）；表单级的错误状态由它在这里清掉 */
  onSubmit: (values: Values) => Promise<void>;
  /** 提交失败时错误的落位（表单字段、表单上方、专门的区块）；不再往外抛 */
  onError: (error: unknown) => void;
}): {
  /** 提交中：给按钮的 loading 和 disabled */
  pending: boolean;
  /** 交给 antd Form 的 onFinish；提交中再被调用直接忽略 */
  submit: (values: Values) => void;
} {
  const { onSubmit, onError } = options;
  const [pending, setPending] = useState(false);
  // “进行中”的标记：同一事件循环里的第二次调用靠它挡下
  const inFlight = useRef(false);

  const submit = (values: Values) => {
    if (inFlight.current) {
      return;
    }
    inFlight.current = true;
    setPending(true);
    onSubmit(values)
      .catch((error: unknown) => {
        onError(error);
      })
      .finally(() => {
        inFlight.current = false;
        setPending(false);
      });
  };

  return { pending, submit };
}
