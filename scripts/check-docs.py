#!/usr/bin/env python3
"""文档的核对，持续集成里每次都跑。用法：python3 scripts/check-docs.py

1. 草稿残留：技术文档、规范和各个代码库的说明里，不留 TODO、待补充、占位符这类没写完的痕迹
2. 引用交叉核对：技术文档和规范里引用的功能点、规则、故事、澄清记录的编号，都要在产品文档里有定义
3. 一致性：产品规格总览里的分域总览和实体表一致；数据模型、总体架构覆盖了规格里的全部实体
4. 相对链接：所有 Markdown 文档里的相对链接都指向存在的文件

只用 Python 的标准库。发现问题时报出位置，退出码是 1。
"""
import argparse
import os
import re
import sys

# 不检查的目录：版本管理、依赖和构建产物，以及只在本机才有的草稿区（.superpowers）和 git worktree（.worktrees）
SKIP_DIRS = {".git", ".gradle", ".next", ".pnpm-store", "build", "coverage", "node_modules",
             "out", "playwright-report", "test-results", "__pycache__", ".superpowers", ".worktrees"}

# 草稿残留只查这些地方。产品文档由产品负责人维护，状态的写法（例如“待复核”）是它的规范，不在这里查
DRAFT_SCAN_DIRS = ("docs/technical", "standards", "features")

DRAFT_PATTERNS = [
    r"\bTODO\b", r"\bTBD\b", r"\bFIXME\b",
    r"(?<![A-Za-z])[xX]{2,}(?![A-Za-z])",
    r"待补充", r"待补(?!充)", r"草稿", r"\?\?\?", r"lorem",
    r"占位(?!符)", r"（原方案）", r"【[^】]*】",
]

ID_PATTERNS = {
    "FS": r"\bFS-[A-Z]+-\d{2}\b",
    "US": r"\bUS-[A-Z]+-\d{2}\b",
    "BR": r"\bBR-\d{2}\b",
    "GR": r"\bGR-\d{2}\b",
    "SEC-R": r"\bSEC-R\d{2}\b",
    "NTF-R": r"\bNTF-R\d{2}\b",
    "Q": r"\bQ-\d{2}\b",
}


class Problems:
    def __init__(self):
        self.items = []

    def add(self, check, message):
        self.items.append(f"[{check}] {message}")


def md_files(root):
    """仓库里全部的 Markdown 文档，路径相对仓库的根目录。"""
    for directory, dirs, files in os.walk(root):
        dirs[:] = sorted(d for d in dirs if d not in SKIP_DIRS)
        for name in sorted(files):
            if name.endswith(".md"):
                yield os.path.relpath(os.path.join(directory, name), root)


def read(root, path):
    with open(os.path.join(root, path), encoding="utf-8") as f:
        return f.read()


def section(text, start, end, where):
    """取出两个标题之间的内容。找不到时直接报告，不往后走。"""
    if start not in text or end not in text:
        raise SystemExit(f"找不到章节：{where} 里应有“{start}”到“{end}”。标题改了的话，同步修改本脚本")
    i = text.index(start)
    return text[i:text.index(end, i)]


def under(path, prefix):
    return path == prefix or path.startswith(prefix + os.sep)


# ---------- 1. 草稿残留 ----------
def check_drafts(root, files, problems):
    print("== 1. 草稿残留")
    scanned = 0
    for path in files:
        # 代码库的说明：各级目录的 README.md（产品文档除外）
        is_readme = os.path.basename(path) == "README.md" and not under(path, "docs/product")
        if not (is_readme or any(under(path, d) for d in DRAFT_SCAN_DIRS)):
            continue
        scanned += 1
        for number, line in enumerate(read(root, path).splitlines(), 1):
            for pattern in DRAFT_PATTERNS:
                if re.search(pattern, line):
                    problems.add(1, f"{path}:{number} 命中 /{pattern}/: {line.strip()[:100]}")
    print(f"  查了 {scanned} 份文档")


# ---------- 2. 引用交叉核对 ----------
def check_references(root, files, problems):
    print("== 2. 引用交叉核对")
    product_texts = [read(root, p) for p in files if under(p, "docs/product")]
    other_texts = [read(root, p) for p in files if not under(p, "docs/product")]

    def collect(pattern, texts):
        found = set()
        for text in texts:
            found |= set(re.findall(pattern, text))
        return found

    defined = {kind: collect(pattern, product_texts) for kind, pattern in ID_PATTERNS.items()}
    used = {kind: collect(pattern, other_texts) for kind, pattern in ID_PATTERNS.items()}
    for kind in ID_PATTERNS:
        missing = sorted(used[kind] - defined[kind])
        print(f"  {kind}: 引用 {len(used[kind])} 个，没有定义的: {missing if missing else '无'}")
        problems.items.extend(f"[2] 引用了没有定义的编号 {m}" for m in missing)

    # “GR-06 至 GR-10”这类区间里的每个编号都要有定义
    formats = {"GR": "{k}-{n:02d}", "BR": "{k}-{n:02d}", "SEC-R": "{k}{n:02d}", "Q": "{k}-{n:02d}"}
    for text in other_texts:
        for match in re.finditer(r"\b(GR|BR|SEC-R|Q)-(\d{2})\s*至\s*(?:GR|BR|SEC-R|Q)-(\d{2})", text):
            kind, low, high = match.group(1), int(match.group(2)), int(match.group(3))
            for number in range(low, high + 1):
                code = formats[kind].format(k=kind, n=number)
                if code not in defined[kind]:
                    problems.add(2, f"区间“{match.group(0)}”里的 {code} 没有定义")


# ---------- 3. 一致性 ----------
def split_names(cell):
    """把表格单元格里列举的对象名拆开。标了“规格之外”的不是规格里的实体，跳过。"""
    names = []
    for raw in re.split(r"[、，；。]", cell):
        raw = raw.strip()
        if not raw or "规格之外" in raw:
            continue
        name = re.sub(r"（[^）]*）", "", raw).strip()
        if name and name != "—":
            names.append(name)
    return names


def table_rows(text, pattern, header=False):
    """按正则取出表格的数据行，去掉表头的分隔行。表头也符合正则时传 header=True，把第一行也去掉。"""
    rows = re.findall(pattern, text, re.M)
    rows = [row for row in rows if not all(set(cell.strip()) <= set("-: ") for cell in row)]
    return rows[1:] if header else rows


def check_consistency(root, files, problems):
    print("== 3. 一致性")
    required = ["docs/product/specs/00-总览.md", "docs/technical/数据模型.md", "docs/technical/总体架构.md"]
    missing_files = [f for f in required if f not in files]
    if missing_files:
        problems.add(3, "缺少文档: " + "、".join(missing_files))
        return

    overview = read(root, "docs/product/specs/00-总览.md")

    # 分域总览：领域 | 实体 | 模块（表头“领域、实体、模块”也符合下面的正则，所以去掉第一行）
    rows = table_rows(section(overview, "### 3.1 分域总览", "### 3.2 账号与家庭域", "功能规格总览"),
                      r"^\|\s*([^|]+?)\s*\|\s*([^|]+?)\s*\|\s*([^|]+?)\s*\|\s*$", header=True)
    domain_of = {}
    overview_names = []
    for domain, entities, _modules in rows:
        for entity in re.split(r"[、，]", entities):
            if entity.strip():
                domain_of[entity.strip()] = domain.strip()
                overview_names.append(entity.strip())

    # 各域的实体表：实体 | 英文名 | …
    rows = table_rows(section(overview, "### 3.2 账号与家庭域", "## 4. 通用规则", "功能规格总览"),
                      r"^\|\s*([\u4e00-\u9fff]+)\s*\|\s*([A-Za-z]+)\s*\|\s*([^|]+?)\s*\|\s*([^|]+?)\s*\|\s*$")
    english_of = {entity.strip(): english.strip() for entity, english, _c, _d in rows}
    entity_names = list(english_of)
    print(f"  分域总览 {len(overview_names)} 个实体；实体表 {len(entity_names)} 行")

    for name in sorted(set(overview_names) - set(entity_names)):
        problems.add(3, f"只在分域总览里: {name}")
    for name in sorted(set(entity_names) - set(overview_names)):
        problems.add(3, f"只在实体表里: {name}")
    for label, names in (("分域总览", overview_names), ("实体表", entity_names)):
        if len(set(names)) != len(names):
            problems.add(3, f"{label}里有重复的实体")

    # 数据模型：领域 | 实体 | 英文名 | 表 | 模块 | 聚合根
    model = read(root, "docs/technical/数据模型.md")
    model_rows = table_rows(
        section(model, "## 4. 实体到表的对照", "## 5. 设计文档的索引", "数据模型"),
        r"^\|\s*([^|]+?)\s*\|\s*([\u4e00-\u9fff]+)\s*\|\s*([A-Za-z]+)\s*\|"
        r"\s*`([a-z_]+)`\s*\|\s*`([a-z]+)`\s*\|\s*([^|]+?)\s*\|\s*$")
    model_names = [r[1].strip() for r in model_rows]
    print(f"  数据模型的对照表 {len(model_rows)} 行")

    # 总体架构的模块表
    architecture = read(root, "docs/technical/总体架构.md")
    modules_text = section(architecture, "### 3.3 模块（限界上下文）", "### 3.4 上下文映射", "总体架构")
    modules = set(re.findall(r"^\| `([a-z]+)` \|", modules_text, re.M))

    for name in sorted(set(model_names) - set(entity_names)):
        problems.add(3, f"数据模型的对照表里多出: {name}")
    for name in sorted(set(entity_names) - set(model_names)):
        problems.add(3, f"数据模型的对照表里缺: {name}")
    for domain, name, english, _table, module, _aggregate in model_rows:
        name, english = name.strip(), english.strip()
        if english_of.get(name) != english:
            problems.add(3, f"{name} 的英文名不一致: 总览 {english_of.get(name)} / 数据模型 {english}")
        if domain_of.get(name) != domain.strip():
            problems.add(3, f"{name} 的领域不一致: 总览 {domain_of.get(name)} / 数据模型 {domain.strip()}")
        if module not in modules:
            problems.add(3, f"数据模型里 {name} 的模块 {module} 不在总体架构的模块表里")

    # 总体架构：模块表和聚合划分表，也要覆盖全部的实体
    rows = table_rows(modules_text, r"^\| `([a-z]+)` \| [^|]+ \| ([^|]+) \| [^|]+ \|$")
    module_of = {}
    for module, entities in rows:
        for entity in split_names(entities):
            module_of[entity] = module
    aggregate_rows = table_rows(
        section(architecture, "### 3.5 聚合", "### 3.6 模块里的构建块", "总体架构"),
        r"^\| `([a-z]+)` \| ([^|]+) \| ([^|]+) \|$")
    aggregate_module_of = {}
    for module, roots, internals in aggregate_rows:
        for entity in split_names(roots) + split_names(internals):
            aggregate_module_of[entity] = module
    print(f"  总体架构的模块表 {len(module_of)} 个归属；聚合划分表 {len(aggregate_module_of)} 个归属")

    for name in entity_names:
        if name not in module_of:
            problems.add(3, f"实体“{name}”没有归入总体架构的模块表")
        if name not in aggregate_module_of:
            problems.add(3, f"实体“{name}”没有出现在总体架构的聚合划分表里")
        elif name in module_of and module_of[name] != aggregate_module_of[name]:
            problems.add(3, f"实体“{name}”在模块表里属于 {module_of[name]}，"
                            f"在聚合划分表里属于 {aggregate_module_of[name]}")
    for name in sorted(set(aggregate_module_of) - set(entity_names)):
        problems.add(3, f"聚合划分表里的“{name}”不是规格里的实体")


# ---------- 4. 相对链接 ----------
def check_links(root, files, problems):
    print("== 4. 相对链接")
    link_pattern = re.compile(r"(?<!!)\[[^\]]*\]\(([^)\s]+)\)")
    checked = 0
    for path in files:
        text = re.sub(r"```.*?```", "", read(root, path), flags=re.S)
        for match in link_pattern.finditer(text):
            target = match.group(1)
            # 外部的地址和页内的锚点不查
            if re.match(r"^[a-z][a-z0-9+.-]*:", target) or target.startswith("#"):
                continue
            checked += 1
            file_part = target.split("#")[0]
            if not file_part:
                continue
            full = os.path.normpath(os.path.join(root, os.path.dirname(path), file_part))
            if not os.path.exists(full):
                problems.add(4, f"{path}: 链接无效 -> {target}")
    print(f"  查了 {checked} 个相对链接")


def main():
    parser = argparse.ArgumentParser(description="文档的核对")
    parser.add_argument("--root", default=os.path.dirname(os.path.dirname(os.path.abspath(__file__))),
                        help="仓库的根目录，默认取本脚本所在的上一级")
    args = parser.parse_args()
    root = os.path.abspath(args.root)
    files = list(md_files(root))

    problems = Problems()
    check_drafts(root, files, problems)
    check_references(root, files, problems)
    check_consistency(root, files, problems)
    check_links(root, files, problems)

    print()
    if problems.items:
        print(f"发现 {len(problems.items)} 个问题:")
        for item in problems.items:
            print("  " + item)
        sys.exit(1)
    print("四项核对通过")


if __name__ == "__main__":
    main()
