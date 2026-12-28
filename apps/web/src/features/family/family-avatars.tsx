/**
 * 只能从客户端的模块树里引入：本模块引了 `@ant-design/icons`，它的入口在
 * 模块顶层调用 `createContext`、整个包没有 `"use client"` 的标记，被服务端
 * 组件直接引入会在构建时出错（家庭页是服务端取数的页面）。要在服务端组件
 * 里用头像时改成导出组件引用，不导出元素；不要给本文件加 `"use client"`
 * （加了之后 `familyAvatar`、键名清单在服务端就成了客户端引用，类型也对不上）。
 */
import {
  CarOutlined,
  CoffeeOutlined,
  CrownOutlined,
  GiftOutlined,
  HeartOutlined,
  HomeOutlined,
  MoonOutlined,
  SafetyOutlined,
  SmileOutlined,
  StarOutlined,
  SunOutlined,
  TeamOutlined,
} from "@ant-design/icons";
import type { ComponentType, ReactNode } from "react";

/**
 * 内置的家庭头像集（设计 4.2）：键是前端定的英文名，接口只存键；接口在
 * 不带头像时返回缺省键 `default`。创建、编辑表单的头像从内置集里选、不选用
 * 系统默认头像，所以选项里不放 `default`。`@ant-design/icons` 6.3.4 里没有
 * “家”以外更贴切的图形，就近选了外形或语义相符的（桂冠、平安盾）；要加键
 * 先确认库里有对应的图形。键到图标的对照：
 *
 * | 键 | 图标 | 语义 |
 * |---|---|---|
 * | `default` | TeamOutlined | 系统默认（一群人） |
 * | `home` | HomeOutlined | 家 |
 * | `heart` | HeartOutlined | 温馨 |
 * | `crown` | CrownOutlined | 桂冠 |
 * | `smile` | SmileOutlined | 笑脸 |
 * | `star` | StarOutlined | 星星 |
 * | `safety` | SafetyOutlined | 平安 |
 * | `coffee` | CoffeeOutlined | 小聚 |
 * | `car` | CarOutlined | 出行 |
 * | `gift` | GiftOutlined | 礼物 |
 * | `sun` | SunOutlined | 阳光 |
 * | `moon` | MoonOutlined | 夜晚 |
 */
const AVATAR_COMPONENTS = {
  default: TeamOutlined,
  home: HomeOutlined,
  heart: HeartOutlined,
  crown: CrownOutlined,
  smile: SmileOutlined,
  star: StarOutlined,
  safety: SafetyOutlined,
  coffee: CoffeeOutlined,
  car: CarOutlined,
  gift: GiftOutlined,
  sun: SunOutlined,
  moon: MoonOutlined,
} as const;

/** 内置头像集的键的联合类型。 */
export type FamilyAvatarKey = keyof typeof AVATAR_COMPONENTS;

/** 内置头像集的全部键名（含 `default`）：判断接口给的键在不在这套集合里用。 */
export const FAMILY_AVATAR_KEYS: FamilyAvatarKey[] = Object.keys(
  AVATAR_COMPONENTS,
) as FamilyAvatarKey[];

/**
 * 头像的选项（创建、编辑表单的下拉用）：内置集里除 `default` 之外的键，
 * 顺序照上表的语义排列。
 */
export const FAMILY_AVATAR_OPTIONS: FamilyAvatarKey[] =
  FAMILY_AVATAR_KEYS.filter((key) => key !== "default");

/**
 * 内置头像集的组件引用（不导出元素，照 `category-icons.tsx` 头部注释的口径）。
 */
export const FAMILY_AVATAR_COMPONENTS: Record<FamilyAvatarKey, ComponentType> =
  AVATAR_COMPONENTS;

/**
 * 按接口存的键取头像的图标（家庭页、成员列表渲染用）。头像在展示块里是必有
 * 的一项，接口对 `avatar` 的唯一约束是字符串（契约里不带枚举），绕过表单的
 * 客户端或换过键的旧数据都可能存一个前端不认识的键——不认识的键回落到
 * `default` 的图标，展示块不缺一格。`avatar` 字段是 null 时返回 undefined：
 * 契约里它是必有字段，null 不是接口会出现的形态，留空让“确实没有数据”和
 * “数据不认识”分开。
 */
export function familyAvatar(key: string | null): ReactNode | undefined {
  if (key === null) {
    return undefined;
  }
  // Object.hasOwn 而不是 in：键来自接口，存成 "toString" 这类原型上的名字时 in 会命中继承属性
  const Component = Object.hasOwn(AVATAR_COMPONENTS, key)
    ? AVATAR_COMPONENTS[key as FamilyAvatarKey]
    : AVATAR_COMPONENTS.default;
  return <Component />;
}
