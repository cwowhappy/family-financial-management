import { describe, expect, it } from "vitest";
import { ApiError } from "@/lib/api-client";
import { fieldErrorsOf, formErrorOf } from "./api-errors";

describe("接口错误到表单的映射", () => {
  it("字段级的错误按 field 落下", () => {
    const error = new ApiError(
      "VALIDATION_FAILED",
      "提交的内容有不符合要求的地方",
      {
        details: [
          {
            field: "username",
            code: "SIZE",
            message: "用户名要 3 到 32 个字符",
          },
          {
            field: "nickname",
            code: "PATTERN",
            message: "昵称里有不允许的字符",
          },
        ],
      },
    );

    expect(fieldErrorsOf(error)).toEqual({
      username: "用户名要 3 到 32 个字符",
      nickname: "昵称里有不允许的字符",
    });
  });

  it("details 为空时给表单级的说明", () => {
    const error = new ApiError("ACC_USERNAME_TAKEN", "这个用户名已经被使用了");

    expect(fieldErrorsOf(error)).toEqual({});
    expect(formErrorOf(error)).toBe("这个用户名已经被使用了");
  });

  it("有字段级的明细时，表单上方不重复显示说明", () => {
    const error = new ApiError(
      "VALIDATION_FAILED",
      "提交的内容有不符合要求的地方",
      {
        details: [
          { field: "username", code: "NOT_BLANK", message: "用户名不能为空" },
        ],
      },
    );

    expect(fieldErrorsOf(error)).toEqual({ username: "用户名不能为空" });
    expect(formErrorOf(error)).toBeUndefined();
  });
});
