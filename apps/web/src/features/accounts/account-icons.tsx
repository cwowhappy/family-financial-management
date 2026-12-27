/**
 * 只能从客户端的模块树里引入：本模块引了 `@ant-design/icons`，它的入口在
 * 模块顶层调用 `createContext`、整个包没有 `"use client"` 的标记，被服务端
 * 组件直接引入会在构建时出错（首页、账户管理页都是服务端取数的页面）。
 * 要在服务端组件里用图标时改成导出组件引用，不导出元素；不要给本文件加
 * `"use client"`（加了之后 `ACCOUNT_ICONS`、`defaultIconFor` 在服务端就成了
 * 客户端引用，类型也对不上）。
 */
import {
  AccountBookOutlined,
  AlipayCircleOutlined,
  BankOutlined,
  CoffeeOutlined,
  CreditCardOutlined,
  DollarOutlined,
  GiftOutlined,
  MoneyCollectOutlined,
  PayCircleOutlined,
  RedEnvelopeOutlined,
  ShoppingOutlined,
  StarOutlined,
  TransactionOutlined,
  WalletOutlined,
  WechatOutlined,
} from "@ant-design/icons";
import type { ReactNode } from "react";
import type { AccountResponse } from "@/lib/api/types.gen";

/**
 * 账户类型的联合：接口契约没有给类型单独命名（内联在 `AccountResponse.type`、
 * `CreateAccountRequest.type`、`UpdateAccountRequest.type` 三处），从生成的
 * 类型里取，随契约走（不手抄五个取值再拼一遍）。
 */
export type AccountTypeValue = AccountResponse["type"];

/**
 * 预置的图标集（设计 3.3、4.3）：键是前端定的名字，值是组件库的图标元素。
 * 接口只存键；每种类型下的键（默认键在先）：
 *
 * | 类型 | 默认键 | 备选键 |
 * |---|---|---|
 * | 现金 CASH | `cash`（钱包） | `red-envelope`（红包）、`account-book`（账本） |
 * | 储蓄卡 DEBIT_CARD | `debit-card`（银行） | `transaction`（交易）、`dollar`（美元） |
 * | 第三方支付 THIRD_PARTY | `third-party`（支付宝） | `wechat`（微信）、`pay-circle`（支付） |
 * | 储值卡 STORED_VALUE | `stored-value`（礼物） | `shopping`（购物）、`coffee`（餐饮） |
 * | 信用卡 CREDIT_CARD | `credit-card`（收账） | `card`（银行卡）、`star`（星标） |
 *
 * 五个默认键按类型命名（类型名转小写、下划线变连字符），服务端在
 * `icon` 为空时按同一套规则填（`Account.create`），两边不商量也能对上。
 */
const ICONS = {
  cash: <WalletOutlined />,
  "red-envelope": <RedEnvelopeOutlined />,
  "account-book": <AccountBookOutlined />,
  "debit-card": <BankOutlined />,
  transaction: <TransactionOutlined />,
  dollar: <DollarOutlined />,
  "third-party": <AlipayCircleOutlined />,
  wechat: <WechatOutlined />,
  "pay-circle": <PayCircleOutlined />,
  "stored-value": <GiftOutlined />,
  shopping: <ShoppingOutlined />,
  coffee: <CoffeeOutlined />,
  "credit-card": <MoneyCollectOutlined />,
  card: <CreditCardOutlined />,
  star: <StarOutlined />,
} as const;

/** 预置图标集的键的联合类型。 */
export type AccountIconKey = keyof typeof ICONS;

/** 预置的图标集：每个键映射到一个图标的元素。 */
export const ACCOUNT_ICONS: Record<AccountIconKey, ReactNode> = ICONS;

/**
 * 每种账户类型的默认图标键（设计 3.3）：穷尽的映射表，类型漏一个编译不过。
 */
const DEFAULT_KEY_BY_TYPE: Record<AccountTypeValue, AccountIconKey> = {
  CASH: "cash",
  DEBIT_CARD: "debit-card",
  THIRD_PARTY: "third-party",
  STORED_VALUE: "stored-value",
  CREDIT_CARD: "credit-card",
};

/** 按账户的类型取默认的图标键（表单预览用，规则和服务端一致）。 */
export function defaultIconFor(type: AccountTypeValue): AccountIconKey {
  return DEFAULT_KEY_BY_TYPE[type];
}
