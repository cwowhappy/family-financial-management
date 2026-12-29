"use client";

import { Alert, Flex, Form, Input, Tag } from "antd";
import type { ReactNode } from "react";
import styles from "@/components/form.module.css";
import { currencyNameOf, decimalsOf } from "@/features/currency/api";
import { formatAmount } from "@/lib/format-amount";
import { exchangeRateRules, settledAmountRules } from "./TransactionFields";

/** 取不到自动汇率时的提示（WEB-U56 的原文）。 */
export const NO_RATE_MESSAGE = "取不到这一天的自动汇率，可以手动填写或稍后重试";

/**
 * 外币消费的两个字段（F-005 设计 4.3，记一笔和编辑共用）：“汇率”（非必填，
 * 按交易日期带出后可手填，输入框下方实时显示折算金额）和“实际扣款金额”
 * （账户币种，默认跟随折算、可改）。来源“自动/手动”的 Tag 在输入框右侧，
 * `suffixExtra` 是 suffix 里的插槽（编辑表单放“恢复自动汇率”按钮，记一笔
 * 不传）。
 *
 * 来源 Tag 挂着无障碍描述的锚点（输入框的 `aria-describedby` 指向它，读屏器
 * 念得出“自动/手动”）；元素常驻 suffix、来源未定时藏起来——suffix 属性本身
 * 不切换，内部子元素的条件挂载不换输入框的节点，是安全的；要避免的是把
 * suffix/prefix 属性在“有元素”和“没有”之间切换，那才会换掉输入框的 DOM
 * 结构（打到一半丢焦点、丢输入）。
 */
export function FxRateFields({
  accountCurrency,
  converted,
  rateTagLabel,
  suffixExtra = null,
}: {
  /** 账户币种：折算显示和实扣校验的小数位、文案用它。 */
  accountCurrency: string;
  /** 折算金额（原币 × 输入框里的汇率）；null 时折算那一行不显示。 */
  converted: string | null;
  /** 来源 Tag 的文字（“自动”/“手动”）；null 时藏起来。 */
  rateTagLabel: string | null;
  /** suffix 里的插槽（编辑表单的“恢复自动汇率”按钮）。 */
  suffixExtra?: ReactNode;
}) {
  return (
    <>
      <Form.Item
        name="exchangeRate"
        label="汇率"
        rules={exchangeRateRules()}
        validateFirst
        extra={
          converted !== null &&
          `折算金额 ${formatAmount(converted, {
            decimals: decimalsOf(accountCurrency),
          })}`
        }
      >
        <Input
          placeholder="按交易日期自动带出，可手填"
          aria-describedby="exchange-rate-source"
          suffix={
            <Flex align="center" gap={4}>
              <Tag
                id="exchange-rate-source"
                style={rateTagLabel === null ? { display: "none" } : undefined}
              >
                {rateTagLabel ?? ""}
              </Tag>
              {suffixExtra}
            </Flex>
          }
        />
      </Form.Item>
      <Form.Item
        name="settledAmount"
        label="实际扣款金额"
        rules={settledAmountRules(
          decimalsOf(accountCurrency),
          currencyNameOf(accountCurrency),
        )}
        validateFirst
      >
        <Input />
      </Form.Item>
    </>
  );
}

/**
 * 同币种、账户币种不是本位币的显示（需求第 26 条，记一笔和编辑共用）：表单
 * 下方按自动汇率折算出本位币金额，取不到时提示、不能保存——这个情形不提供
 * 手动汇率（补充说明第 13 条），所以只有显示、没有输入项。
 */
export function SameNonBaseResult({
  baseCurrency,
  baseConverted,
  rateUnavailable,
}: {
  /** 本位币（折算显示的小数位用它）。 */
  baseCurrency: string;
  /** 折算出的本位币金额；null 时折算那一行不显示。 */
  baseConverted: string | null;
  /** 折算的汇率取不到（NONE 或请求失败）：显示提示、提交按钮由表单禁用。 */
  rateUnavailable: boolean;
}) {
  return (
    <>
      {baseConverted !== null && (
        <div className={styles.hint}>
          {`折算金额 ${formatAmount(baseConverted, {
            decimals: decimalsOf(baseCurrency),
          })}`}
        </div>
      )}
      {rateUnavailable && (
        <Alert
          type="warning"
          showIcon
          title={NO_RATE_MESSAGE}
          className={styles.hint}
        />
      )}
    </>
  );
}
