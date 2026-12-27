"use client";

import { Alert, Button, Checkbox, Form, Input, Radio, Select } from "antd";
import { useRouter } from "next/navigation";
import { useState } from "react";
import styles from "@/components/form.module.css";
import { useCurrentLedger } from "@/features/app-shell/components/current-ledger";
import { CATEGORY_ICONS, type CategoryIconKey } from "../category-icons";
import {
  buildCategoryTree,
  descendantIds,
  flattenTree,
  indentLabel,
  type CategoryTypeValue,
} from "../category-tree";
import { ApiError } from "@/lib/api-client";
import { applyApiErrorToForm } from "@/lib/api-form-error";
import { useFormSubmit } from "@/lib/use-form-submit";
import type {
  CategoryResponse,
  CreateCategoryRequest,
  UpdateCategoryRequest,
} from "@/lib/api/types.gen";
import { createCategory, updateCategory } from "../api";

/** 表单里有的字段：服务端错误里能对上输入框的才落到输入框下（照 F-001 的写法）。 */
const FIELDS = [
  "type",
  "name",
  "parentId",
  "icon",
  "passiveIncome",
  "principalFlow",
] as const;

/** 类型的选项：支出在前（默认），照记一笔表单的写法。 */
const TYPE_OPTIONS: { value: CategoryTypeValue; label: string }[] = [
  { value: "EXPENSE", label: "支出" },
  { value: "INCOME", label: "收入" },
];

/**
 * 落到父分类的输入框下的错误码（WEB-U13）：接口的 `CategoryErrorCode` 里和
 * 父分类有关的是这四个，其余的落表单上方。
 */
const PARENT_ERROR_CODES = new Set([
  "CAT_PARENT_CYCLE",
  "CAT_DEPTH_EXCEEDED",
  "CAT_PARENT_NOT_USABLE",
  "CAT_PARENT_HIDDEN",
]);

/** 表单值：父分类用空字符串表示一级（接口的 `parentId` 不带表示一级）。 */
interface CategoryFormValues {
  type: CategoryTypeValue;
  name: string;
  parentId: string;
  icon?: CategoryIconKey;
  passiveIncome?: boolean;
  principalFlow?: boolean;
}

/** 图标的选项：内置图标集的键，标签就是图标本身（照 AccountForm 的写法）。 */
const ICON_OPTIONS = (Object.keys(CATEGORY_ICONS) as CategoryIconKey[]).map(
  (key) => ({ value: key, label: CATEGORY_ICONS[key] }),
);

/**
 * 父分类的选项（设计 4.2、WEB-U11）：同类型、状态正常、不在排除集合（编辑时
 * 是自己和自己的下级）里、没到第三级（第三级不能再当父分类）的分类。一级的
 * 排在前面、下级缩进一级，最前面有一项「无」（一级）。当前值的父分类不在
 * 这些选项里时（父分类已隐藏的下级还能编辑，隐藏有下级的分类要先处理下级），
 * 从整份列表里按标识找到它、注明现状加进选项，不然选择框会显示一串标识
 * （照流水编辑 `withCurrentOption` 的做法，F-002 遗留第 8 条），提交时原样。
 */
function parentOptions(
  categories: CategoryResponse[],
  type: CategoryTypeValue,
  excluded: ReadonlySet<string>,
  currentParentId: string | null,
) {
  const eligible = categories.filter(
    (category) =>
      category.type === type &&
      category.status === "ACTIVE" &&
      !excluded.has(category.id),
  );
  const rows = flattenTree(buildCategoryTree(eligible, type))
    .filter((row) => row.depth <= 1) // 第三级不能再当父分类
    .sort((a, b) => a.depth - b.depth); // 一级的在前（WEB-U11），同层保持原有次序
  const options: { value: string; label: string }[] = [
    { value: "", label: "无" },
  ];
  if (
    currentParentId !== null &&
    !rows.some((row) => row.category.id === currentParentId)
  ) {
    const currentParent = categories.find(
      (category) => category.id === currentParentId,
    );
    if (currentParent) {
      options.push({
        value: currentParent.id,
        label:
          currentParent.status === "HIDDEN"
            ? `${currentParent.name}（已隐藏）`
            : currentParent.name,
      });
    }
  }
  options.push(
    ...rows.map((row) => ({
      value: row.category.id,
      label: indentLabel(row.depth, row.category.name),
    })),
  );
  return options;
}

/**
 * 新增和编辑分类的表单（设计 4.2）：类型在新增时可选（默认支出）、编辑时
 * 只显示不能改（WEB-U15）；名称必填、最多 10 个字；父分类选填（选项照
 * WEB-U11）；图标选填（内置图标集，不选时正文里不带）；被动收入只有收入
 * 分类显示；本金往来是勾选。接口的错误里，`CAT_NAME_DUPLICATE` 落名称、
 * 四个父分类的码落父分类（WEB-U13），其余落表单上方；保存成功回管理页。
 */
/**
 * 编辑模式必须带上分类，新建模式不用：属性收成判别的联合，提交时不用再判空。
 */
export function CategoryForm({
  mode,
  category,
  categories,
  initialType,
}:
  | {
      mode: "create";
      category?: undefined;
      categories: CategoryResponse[];
      /** 地址栏 `?type=` 指定的初始类型（设计 4.1），缺省支出 */
      initialType?: CategoryTypeValue;
    }
  | {
      mode: "edit";
      category: CategoryResponse;
      categories: CategoryResponse[];
      initialType?: undefined;
    }) {
  const ledger = useCurrentLedger();
  const router = useRouter();
  const [form] = Form.useForm<CategoryFormValues>();
  const [formError, setFormError] = useState<string | null>(null);

  const defaultType = category?.type ?? initialType ?? "EXPENSE";
  // 图标的预填跟类型无关；父分类的选项和「被动收入」的出现跟着类型走
  const type = Form.useWatch("type", { form, preserve: true }) ?? defaultType;
  // 编辑时不能选自己和自己的下级当父分类（含已隐藏的下级）
  const excluded =
    mode === "edit"
      ? descendantIds(categories, [category.id])
      : new Set<string>();
  // 当前值的父分类（可能已隐藏）：不在正常选项里时要注明现状留在选项里
  const currentParentId = mode === "edit" ? category.parentId : null;

  const initialValues: CategoryFormValues =
    mode === "edit" && category
      ? {
          type: category.type,
          name: category.name,
          parentId: category.parentId ?? "",
          // 接口只存内置集的键；键不在集合里时不预选，免得选项里找不到它
          icon:
            category.icon && category.icon in CATEGORY_ICONS
              ? (category.icon as CategoryIconKey)
              : undefined,
          passiveIncome: category.isPassiveIncome,
          principalFlow: category.isPrincipalFlow,
        }
      : {
          type: initialType ?? "EXPENSE",
          name: "",
          parentId: "",
          passiveIncome: false,
          principalFlow: false,
        };

  const { pending, submit } = useFormSubmit<CategoryFormValues>({
    // 只管发请求和成功之后的事（跳转、刷新）
    onSubmit: async (values) => {
      setFormError(null);
      const name = values.name.trim();
      // 选填项不带：parentId 不带是一级、icon 不带是清掉（PUT 是整体替换）
      const optional = {
        ...(values.parentId ? { parentId: values.parentId } : {}),
        ...(values.icon ? { icon: values.icon } : {}),
      };
      // 被动收入只有收入分类能带：支出分类的正文里它是 false（接口会拒）
      const passiveIncome =
        values.type === "INCOME" && values.passiveIncome === true;
      const flags = {
        passiveIncome,
        principalFlow: values.principalFlow === true,
      };
      if (mode === "create") {
        const body: CreateCategoryRequest = {
          type: values.type,
          name,
          ...optional,
          ...flags,
        };
        await createCategory(ledger.id, body);
      } else {
        // 编辑的正文里没有 type（类型不能改，WEB-U15）
        const body: UpdateCategoryRequest = { name, ...optional, ...flags };
        await updateCategory(ledger.id, category.id, body);
      }
      // 成功后回到分类管理，刷新让服务端重新取数（设计 4.2）
      router.push("/settings/categories");
      router.refresh();
    },
    // 失败时错误的落位（WEB-U13）
    onError: (error) => {
      if (!(error instanceof ApiError)) {
        setFormError("请求没有成功");
        return;
      }
      if (error.code === "CAT_NAME_DUPLICATE") {
        // WEB-U13：重名的说明落在名称的输入框下面
        form.setFields([{ name: "name", errors: [error.message] }]);
        return;
      }
      if (PARENT_ERROR_CODES.has(error.code)) {
        // WEB-U13：和父分类有关的说明落在父分类的输入框下面
        form.setFields([{ name: "parentId", errors: [error.message] }]);
        return;
      }
      setFormError(applyApiErrorToForm(form, error, FIELDS));
    },
  });

  return (
    <>
      {formError && (
        <Alert
          type="error"
          showIcon
          title={formError}
          className={styles.hint}
        />
      )}
      <Form
        form={form}
        layout="vertical"
        onFinish={submit}
        initialValues={initialValues}
      >
        <Form.Item name="type" label="类型">
          <Radio.Group
            optionType="button"
            options={TYPE_OPTIONS}
            disabled={mode === "edit"}
            onChange={() => {
              // 换类型后父分类的选项跟着换，已选的父分类不再属于新类型，退回「无」
              form.setFieldValue("parentId", "");
            }}
          />
        </Form.Item>
        <Form.Item
          name="name"
          label="名称"
          rules={[
            { required: true, whitespace: true, message: "请输入名称" },
            { max: 10, message: "名称最多 10 个字" },
          ]}
        >
          <Input />
        </Form.Item>
        <Form.Item name="parentId" label="父分类">
          <Select
            options={parentOptions(categories, type, excluded, currentParentId)}
            virtual={false}
          />
        </Form.Item>
        <Form.Item name="icon" label="图标">
          <Select options={ICON_OPTIONS} virtual={false} allowClear />
        </Form.Item>
        {type === "INCOME" && (
          <Form.Item name="passiveIncome" valuePropName="checked">
            <Checkbox>被动收入</Checkbox>
          </Form.Item>
        )}
        <Form.Item name="principalFlow" valuePropName="checked">
          <Checkbox>本金往来</Checkbox>
        </Form.Item>
        <Button
          type="primary"
          htmlType="submit"
          loading={pending}
          disabled={pending}
        >
          保存
        </Button>
      </Form>
    </>
  );
}
