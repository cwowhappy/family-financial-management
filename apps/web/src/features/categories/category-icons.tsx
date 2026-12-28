/**
 * 只能从客户端的模块树里引入：本模块引了 `@ant-design/icons`，它的入口在
 * 模块顶层调用 `createContext`、整个包没有 `"use client"` 的标记，被服务端
 * 组件直接引入会在构建时出错（分类与标签管理页是服务端取数的页面）。要在
 * 服务端组件里用图标时改成导出组件引用，不导出元素；不要给本文件加
 * `"use client"`（加了之后 `CATEGORY_ICONS`、`categoryIcon` 在服务端就成了
 * 客户端引用，类型也对不上）。
 */
import {
  AppleOutlined,
  AppstoreOutlined,
  CarOutlined,
  CoffeeOutlined,
  FundOutlined,
  GiftOutlined,
  GlobalOutlined,
  HeartOutlined,
  HomeOutlined,
  MedicineBoxOutlined,
  MobileOutlined,
  PayCircleOutlined,
  PlayCircleOutlined,
  ReadOutlined,
  ShoppingOutlined,
  SmileOutlined,
} from "@ant-design/icons";
import type { ReactNode } from "react";

/**
 * 内置的分类图标集（设计 4.2、4.3）：键是前端定的英文名，接口只存键；
 * 预置分类的图标是空的，管理页和选项里“有图标的才显示”，所以不需要默认
 * 图标。`@ant-design/icons` 6.3.4 里没有餐饮、交通、旅行的专用图形，就近
 * 选了外形相符的（苹果、汽车、地球仪）；也没有饮品、公共交通、猫狗的图形，
 * 所以 `drink`、`transport` 两个键没有收录（不拿 `coffee`、`car` 凑成两个键
 * 同一个图标，选择器里像缺陷），宠物用心形代。要加键先确认库里有对应的图形。
 * 键到图标的对照：
 *
 * | 键 | 图标 | 语义 |
 * |---|---|---|
 * | `food` | AppleOutlined | 餐饮（苹果） |
 * | `coffee` | CoffeeOutlined | 咖啡、饮品 |
 * | `car` | CarOutlined | 汽车、交通 |
 * | `home` | HomeOutlined | 住房、家居 |
 * | `shopping` | ShoppingOutlined | 购物 |
 * | `entertainment` | PlayCircleOutlined | 娱乐、影音 |
 * | `medical` | MedicineBoxOutlined | 医疗 |
 * | `education` | ReadOutlined | 教育、书籍 |
 * | `travel` | GlobalOutlined | 旅行 |
 * | `gift` | GiftOutlined | 礼物 |
 * | `pet` | HeartOutlined | 宠物（心形，宠物是家人） |
 * | `baby` | SmileOutlined | 孩子 |
 * | `phone` | MobileOutlined | 话费、数码 |
 * | `salary` | PayCircleOutlined | 工资 |
 * | `investment` | FundOutlined | 投资理财 |
 * | `other` | AppstoreOutlined | 其他 |
 */
const ICONS = {
  food: <AppleOutlined />,
  coffee: <CoffeeOutlined />,
  car: <CarOutlined />,
  home: <HomeOutlined />,
  shopping: <ShoppingOutlined />,
  entertainment: <PlayCircleOutlined />,
  medical: <MedicineBoxOutlined />,
  education: <ReadOutlined />,
  travel: <GlobalOutlined />,
  gift: <GiftOutlined />,
  pet: <HeartOutlined />,
  baby: <SmileOutlined />,
  phone: <MobileOutlined />,
  salary: <PayCircleOutlined />,
  investment: <FundOutlined />,
  other: <AppstoreOutlined />,
} as const;

/** 内置图标集的键的联合类型。 */
export type CategoryIconKey = keyof typeof ICONS;

/** 内置的分类图标集：每个键映射到一个图标的元素。 */
export const CATEGORY_ICONS: Record<CategoryIconKey, ReactNode> = ICONS;

/**
 * 按接口存的键取图标；接口里没有的键、或图标字段是 null 时是 undefined
 * （调用方不显示，不需要默认图标）。
 */
export function categoryIcon(key: string | null): ReactNode | undefined {
  // Object.hasOwn 而不是 in：键来自接口，存成 "toString" 这类原型上的名字时 in 会命中继承属性
  return key !== null && Object.hasOwn(ICONS, key)
    ? CATEGORY_ICONS[key as CategoryIconKey]
    : undefined;
}
