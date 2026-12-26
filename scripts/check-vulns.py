#!/usr/bin/env python3
"""接口服务依赖的漏洞判断，持续集成里跟在 OSV-Scanner 之后跑。用法：python3 scripts/check-vulns.py <osv 的 JSON>

读 OSV-Scanner --format=json 的输出，逐条漏洞取严重程度：
1. 先看公告自带的评级（database_specific.severity）
2. 没有评级时按 CVSS 3 的向量（severity[].score）用规范公式算基础分

口径和前端的 pnpm audit 一致（决策 10、设计 5.5 节）：7.0 及以上算高危，9.0 及以上算危急。
有高危或危急时逐条打印编号和评级，退出码是 1；两样都没有的打印出来提醒，不拦截。

只用 Python 的标准库。
"""
import argparse
import json
import sys
from decimal import Decimal, ROUND_CEILING

# 公告自带的评级（database_specific.severity）到级别的映射；OSV 用 MODERATE，别处用 MEDIUM
RATING_LEVELS = {"CRITICAL": "危急", "HIGH": "高危", "MODERATE": "中危", "MEDIUM": "中危", "LOW": "低危"}

# 级别的轻重：重复出现的编号取更重的那次
LEVEL_RANK = {"低危": 0, "中危": 1, "高危": 2, "危急": 3}
# 高危及及以上：持续集成里要拦的级别
BLOCKING_LEVELS = ("高危", "危急")

# CVSS 3.1 的规范（FIRST）：各度量取值到数值的对照
ATTACK_VECTOR = {"N": "0.85", "A": "0.62", "L": "0.55", "P": "0.20"}
ATTACK_COMPLEXITY = {"L": "0.77", "H": "0.44"}
# 权限要求的数值随范围（S：U 不变 / C 变化）变化
PRIVILEGES_REQUIRED = {"N": "0.85", "L": {"U": "0.62", "C": "0.68"}, "H": {"U": "0.27", "C": "0.50"}}
USER_INTERACTION = {"N": "0.85", "R": "0.62"}
CIA = {"H": "0.56", "L": "0.22", "N": "0"}
SCOPE_WEIGHT = {"U": "6.42", "C": "7.52"}

REQUIRED_METRICS = {
    "AV": ATTACK_VECTOR,
    "AC": ATTACK_COMPLEXITY,
    "UI": USER_INTERACTION,
    "C": CIA,
    "I": CIA,
    "A": CIA,
}


def parse_vector(vector):
    """把 CVSS 3 的向量解析成 度量->取值 的字典；不是 CVSS 3 或度量、取值不合法时是 None。"""
    if not isinstance(vector, str) or not vector.startswith("CVSS:3"):
        return None
    metrics = {}
    for part in vector.split("/"):
        key, _, value = part.partition(":")
        metrics[key] = value
    if metrics.get("S") not in SCOPE_WEIGHT:
        return None
    pr = metrics.get("PR")
    if pr not in PRIVILEGES_REQUIRED:
        return None
    for key, table in REQUIRED_METRICS.items():
        if metrics.get(key) not in table:
            return None
    return metrics


def base_score(vector):
    """CVSS 3.1 的基础分（向上取到一位小数）；向量解析不了时是 None。用 Decimal 避免浮点误差。"""
    metrics = parse_vector(vector)
    if metrics is None:
        return None
    av = Decimal(ATTACK_VECTOR[metrics["AV"]])
    ac = Decimal(ATTACK_COMPLEXITY[metrics["AC"]])
    pr_value = PRIVILEGES_REQUIRED[metrics["PR"]]
    pr = Decimal(pr_value[metrics["S"]] if isinstance(pr_value, dict) else pr_value)
    ui = Decimal(USER_INTERACTION[metrics["UI"]])
    c = Decimal(CIA[metrics["C"]])
    i = Decimal(CIA[metrics["I"]])
    a = Decimal(CIA[metrics["A"]])
    iss = 1 - (1 - c) * (1 - i) * (1 - a)
    if metrics["S"] == "U":
        impact = Decimal(SCOPE_WEIGHT["U"]) * iss
    else:
        impact = (
            Decimal(SCOPE_WEIGHT["C"]) * (iss - Decimal("0.029"))
            - Decimal("3.25") * (iss - Decimal("0.02")) ** 15
        )
    exploitability = Decimal("8.22") * av * ac * pr * ui
    if impact <= 0:
        return Decimal("0.0")
    score = impact + exploitability
    if metrics["S"] == "C":
        score = Decimal("1.08") * score
    score = min(score, Decimal("10"))
    # 规范要求 Roundup：向上取到一位小数
    return score.quantize(Decimal("0.1"), rounding=ROUND_CEILING)


def level_of_score(score):
    """基础分到级别：9.0 及以上危急，7.0 及以上高危，4.0 及以上中危，其余低危。"""
    if score >= 9:
        return "危急"
    if score >= 7:
        return "高危"
    if score >= 4:
        return "中危"
    return "低危"


def severity_of(vulnerability):
    """一条漏洞的 (级别, 说明)；级别是 None 表示两样都没有，提醒后不拦截。"""
    rating = (vulnerability.get("database_specific") or {}).get("severity")
    if isinstance(rating, str):
        level = RATING_LEVELS.get(rating.strip().upper())
        if level is not None:
            return level, f"公告评级 {rating.strip().upper()}"
    for entry in vulnerability.get("severity") or []:
        if str(entry.get("type", "")).strip().upper() != "CVSS_V3":
            continue  # CVSS v4 的向量不能用 3.1 的公式算，当作没有处理
        score = base_score(entry.get("score"))
        if score is not None:
            return level_of_score(score), f"CVSS 向量算出基础分 {score}"
    return None, ""


def check(report_text, out):
    """读 OSV-Scanner 的 JSON 输出，打印判断结果，返回退出码。"""
    report = json.loads(report_text)
    found = {}
    unknown = []
    for result in report.get("results") or []:
        for package in result.get("packages") or []:
            for vulnerability in package.get("vulnerabilities") or []:
                identifier = str(vulnerability.get("id", "<公告没有编号>"))
                level, detail = severity_of(vulnerability)
                if level is None:
                    unknown.append(identifier)
                elif identifier not in found or LEVEL_RANK[level] > LEVEL_RANK[found[identifier][0]]:
                    found[identifier] = (level, detail)

    for identifier in unknown:
        print(f"提醒：{identifier} 既没有公告评级也没有 CVSS 向量，请到 osv.dev 上人工核对", file=out)

    blocking = [(identifier, level, detail) for identifier, (level, detail) in found.items() if level in BLOCKING_LEVELS]
    for identifier, level, detail in sorted(blocking):
        print(f"{level}：{identifier}（{detail}）", file=out)
    if blocking:
        print(f"发现 {len(blocking)} 条高危及以上的已知漏洞，持续集成不通过", file=out)
        return 1
    print(f"没有高危及以上的已知漏洞（其余 {len(found)} 条是中低危）", file=out)
    return 0


def main(argv=None):
    parser = argparse.ArgumentParser(description="判断 OSV-Scanner 的结果里有没有高危及以上的漏洞")
    parser.add_argument("report", help="OSV-Scanner --format=json 的输出文件")
    args = parser.parse_args(argv)
    try:
        with open(args.report, encoding="utf-8") as f:
            return check(f.read(), sys.stdout)
    except OSError as error:
        print(f"读不了 {args.report}：{error}", file=sys.stderr)
        return 2
    except ValueError as error:  # json.JSONDecodeError 是 ValueError 的子类
        print(f"{args.report} 不是合法的 JSON：{error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
