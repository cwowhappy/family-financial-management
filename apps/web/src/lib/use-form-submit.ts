"use client";

import { useRef, useState } from "react";

/**
 * 表单提交的公共骨架（设计 5.1、决策 12）：账户、编辑流水、记一笔、转账
 * 四个表单（和后面 F-003 新加的表单）都用它，不再各抄一份 `pending` 加
 * `try/catch` 的骨架。
 *
 * `submit` 在提交期间再被调用直接忽略。提交中的再提交有两道：按钮的
 * `disabled` 是第一道，回车的隐式提交会去点默认按钮，禁用的按钮挡下它；
 * 函数上的标记兜住不经过按钮的提交：显式带提交按钮的 `requestSubmit(button)`，
 * 或者程序化派发的 submit 事件（WEB-U19 的做法）——按钮保护不到的情形。
 * 标记用 `useRef`，`useState` 的值在同一个事件循环里来不及更新，连续两次
 * 调用看到的都还是“没在提交”。`onSubmit` 返回或抛错（包括在返回 promise
 * 之前同步抛的）之后都把标记和 `pending` 复位；错误交给 `onError` 落位，
 * 不往外抛。`onError` 自己抛错（表单的程序错误）不吞掉：同步的路径照旧往外
 * 抛，异步的路径上是一次没有被处理的 rejection，两条路径都先复位再抛。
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
    // 同步抛的函数也能赋给返回 Promise 的签名：它的错在 .catch 挂上之前
    // 就抛出来了，要在 try 里接住，否则标记和 pending 都不复位，
    // 之后每次提交都被护栏吞掉
    const reset = () => {
      inFlight.current = false;
      setPending(false);
    };
    try {
      onSubmit(values)
        .catch((error: unknown) => {
          onError(error);
        })
        .finally(reset);
    } catch (error) {
      // onError 自己再抛（表单的程序错误）照旧往外走，不吞掉；但复位一定执行
      try {
        onError(error);
      } finally {
        reset();
      }
    }
  };

  return { pending, submit };
}
