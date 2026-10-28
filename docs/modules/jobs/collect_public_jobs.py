"""Fetch public TME campus listings and optionally import only C-owned public records.

Standard library only. No cookies, login, browser challenge bypass, or private APIs.
Job descriptions are not republished: keep short skill terms and an attributed summary.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import time
from datetime import datetime, timedelta, timezone
from urllib.request import Request, urlopen
from urllib.parse import urlparse, parse_qs
from urllib.error import HTTPError, URLError

PROVIDER = "TME_CAMPUS"
BASE = "https://join.tencentmusic.com"
PREFIX = "public-tme-"
# Selected identifiers come from the live official campus list, not invented jobs.
ROLES = [
    ("backend", "后端开发", "engineering", ["12186", "13091"], "参与服务端接口与业务系统开发，关注程序质量和系统基础。"),
    ("frontend", "前端开发", "engineering", ["12190", "13097"], "参与网页与移动端界面的功能实现、体验改进和工程建设。"),
    ("mobile", "移动客户端开发", "engineering", ["11658", "13092", "14069"], "参与移动端功能研发与性能体验改进。"),
    ("testing", "软件测试与测试开发", "engineering", ["11661", "11729", "13096"], "通过测试设计与技术工具检查软件质量，协助定位问题。"),
    ("data-analysis", "数据分析", "data", ["11665", "11722", "14988"], "整理和分析业务数据，向业务团队说明数据结果。"),
    ("data-engineering", "数据工程", "data", ["14175", "11723"], "参与数据处理与数据平台建设，关注数据使用效率和质量。"),
    ("machine-learning", "机器学习与算法", "data", ["11670", "11726"], "研究和应用机器学习方法，结合业务问题开展实验评估。"),
    ("product", "产品策划", "business", ["14488", "13086", "14624"], "围绕用户需求协助规划产品功能，跟进设计和实现。"),
    ("operations", "产品与用户运营", "business", ["14489", "13087", "14998"], "参与产品运营活动与用户反馈分析，跟踪运营效果。"),
    ("design", "视觉与交互设计", "business", ["11672", "11734", "11671"], "参与视觉表达或交互体验设计，通过设计方案沟通产品体验。"),
    ("marketing", "市场与品牌传播", "business", ["14401", "15042"], "参与市场活动、传播内容或品牌项目的策划执行。"),
    ("hr", "人力资源", "business", ["12206", "15036"], "协助人力资源相关项目，处理资料、沟通与执行工作。"),
]
SKILLS = [
    (r"JS/TS/HTML/CSS(?:/Node\.js)?|JavaScript|HTML|CSS|TypeScript", "web_basics", "Web 前端技术基础"),
    (r"数据结构", "data_structures", "数据结构基础"),
    (r"算法", "algorithms", "算法基础"),
    (r"(?<![A-Za-z])SQL(?![A-Za-z])", "sql", "SQL 数据处理"),
    (r"Python", "python", "Python 编程"),
    (r"C\+\+", "cpp", "C++ 编程"),
    (r"(?<![A-Za-z])Java(?![A-Za-z])", "java", "Java 编程"),
    (r"Linux", "linux", "Linux 基础"),
    (r"数据库", "databases", "数据库基础"),
    (r"网络协议|TCP/IP", "networking", "网络协议基础"),
    (r"机器学习", "machine_learning", "机器学习基础"),
    (r"统计", "statistics", "统计分析基础"),
    (r"Excel", "excel", "Excel 工具使用"),
    (r"数据分析", "data_analysis", "数据分析能力"),
    (r"逻辑", "logical_reasoning", "逻辑分析能力"),
    (r"需求", "requirements_analysis", "需求理解与分析"),
    (r"测试", "testing", "软件测试基础"),
    (r"交互", "interaction_design", "交互设计基础"),
    (r"视觉|美术", "visual_design", "视觉设计基础"),
    (r"Photoshop|(?<![A-Za-z])PS(?![A-Za-z])", "photoshop", "图像设计工具使用"),
    (r"文案|写作", "writing", "内容写作"),
    (r"策划", "planning", "策划能力"),
    (r"运营", "operations", "运营理解"),
    (r"人力资源", "human_resources", "人力资源专业基础"),
    (r"沟通", "communication", "沟通表达"),
    (r"团队|合作|协作", "collaboration", "团队协作"),
    (r"英语|英文", "english", "英语能力"),
]


def fetch_json(path):
    request = Request(BASE + "/api" + path, headers={"Accept": "application/json", "User-Agent": "JobAssistant-PublicJobs/1.0 (local educational project)"})
    for attempt in range(2):
        try:
            with urlopen(request, timeout=20) as response:
                data = response.read(2_000_001)
            break
        except HTTPError:
            raise  # Do not retry access restrictions or challenges.
        except (URLError, TimeoutError):
            if attempt:
                raise
            time.sleep(2)
    if len(data) > 2_000_000:
        raise ValueError("Source response exceeds 2 MB")
    result = json.loads(data)
    if str(result.get("code")) != "200":
        raise ValueError("Public source did not return success")
    time.sleep(0.5)
    return result["data"]


def extract_requirements(text):
    """Conservative terms only: alternatives remain one group; preferences stay BONUS."""
    found = {}
    for line in re.split(r"[\n；;，]", text):
        group = "BONUS" if re.search(r"优先|加分|更佳|最好", line) else "CORE"
        language_matches = re.findall(r"C\+\+|Java(?!Script)|Python|编程语言", line, re.I)
        alternatives = bool(re.search(r"一种|一门|不限于|或|任一|任意|其一", line)) or len(language_matches) > 1
        language = re.search(r"C\+\+|Java(?!Script)|Python|编程语言", line, re.I)
        if alternatives and language:
            key = "analysis_tools" if re.search(r"SQL", line, re.I) else "programming_language"
            label = "编程或数据处理工具（按官网范围核对）" if key == "analysis_tools" else "编程语言基础（按官网范围核对）"
            if key not in found or found[key][1] == "BONUS" and group == "CORE":
                found[key] = (label, group, language.group())
        for pattern, key, label in SKILLS:
            if alternatives and language and key in {"python", "cpp", "java", "sql"}:
                continue
            match = re.search(pattern, line, re.I)
            if match and (key not in found or found[key][1] == "BONUS" and group == "CORE"):
                found[key] = (label, group, match.group())
    # Keep a small, inspectable set; never invent a requirement for an empty source.
    selected = sorted(found.items(), key=lambda x: x[1][1] == "BONUS")[:6]
    return [dict(id=key, key=key, label=label, group=group, weight=1, requiredLevel=None,
                 sourceQuote=quote, learningAdvice="") for key, (label, group, quote) in selected]


def iso(value):
    return value.astimezone(timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")


def make_posting(detail, role, now, profile=False):
    key, name, category, _, summary = role
    requirements = extract_requirements(detail["requirement"])
    if not requirements:
        raise ValueError("No supported explicit requirements for official position " + str(detail["id"]))
    cities = [x["label"] for x in detail.get("work_city", []) if x.get("label")]
    if not cities or detail.get("job_type") not in (10, 20, 30):
        raise ValueError("Position is outside the supported domestic campus scope")
    education = re.search(r"(?:本科|硕士|博士)(?:及以上|以上)?(?:学历)?", detail["requirement"])
    source_url = BASE + "/campus/post-details/?id=" + str(detail["id"])
    employment = "公开招聘资料整理的通用画像" if profile else detail["job_type_descr"]
    # This text is an attributed editorial summary, not a replacement for the source JD.
    excerpt = ("公开信息整理摘要，非完整 JD。" + summary + " 能力要点：" + "、".join(x["label"] for x in requirements)
               + "。具体要求、可选技术范围、招聘对象及投递状态请查看企业官网。")
    return dict(title=name if profile else detail["name"], categoryId=PREFIX + category,
                directionId="" if profile else PREFIX + key, company="" if profile else "腾讯音乐娱乐集团",
                responsibilities=summary, rawJd=excerpt, requirements=requirements,
                conditions=dict(city="" if profile else "、".join(cities), education="" if profile else education.group() if education else "", grade=""),
                status="PUBLISHED" if profile else "ACTIVE", source="腾讯音乐官方校招资料整理" if profile else "腾讯音乐官方校园招聘",
                sourceUrl=source_url, sourceKey=("profile-" + key) if profile else str(detail["id"]), validUntil=None,
                sourceEvidence=dict(provider=PROVIDER, retrievedAt=iso(now), publishedDate=detail.get("date", ""),
                                    employmentType=employment, cities=[] if profile else cities,
                                    reviewAfter=iso(now + timedelta(days=7)),
                                    contentHash=hashlib.sha256((detail.get("duty", "") + "\n" + detail["requirement"]).encode()).hexdigest()))


def collect():
    first = fetch_json("/uc-job/list?page=1")
    pages = first["_meta"]["page_count"]
    if not 1 <= pages <= 20:
        raise ValueError("Unexpected source pagination")
    items = first["items"]
    for page in range(2, pages + 1):
        items.extend(fetch_json("/uc-job/list?page=" + str(page))["items"])
    listed = {str(x["id"]): x for x in items}
    now = datetime.now(timezone.utc)
    dataset = dict(schemaVersion=1, datasetId="tme-campus-" + now.strftime("%Y%m%d"), categories=[], profiles=[], recruitments=[])
    for key, name in [("engineering", "软件与工程"), ("data", "数据与智能"), ("business", "产品与商业")]:
        dataset["categories"].append(dict(id=PREFIX + key, value=dict(name=name, parentId="")))
    for role in ROLES:
        profile_added = False
        for identifier in role[3]:
            if identifier not in listed:
                print("SKIP no longer listed:", identifier, flush=True)
                continue
            detail = fetch_json("/uc-job/info?id=" + identifier)
            if str(detail.get("id")) != identifier or detail.get("name") != listed[identifier]["name"]:
                raise ValueError("Source list/detail mismatch for " + identifier)
            posting = make_posting(detail, role, now)
            dataset["recruitments"].append(dict(id=PREFIX + "job-" + identifier, value=posting))
            if not profile_added:
                dataset["profiles"].append(dict(id=PREFIX + role[0], value=make_posting(detail, role, now, profile=True)))
                profile_added = True
            print("Fetched", identifier, detail["job_type_descr"], detail["name"], flush=True)
        if not profile_added:
            raise ValueError("No currently listed source supports direction " + role[0])
    return dataset


def sql_text(value):
    # All untrusted source text is encoded as a literal, never interpolated SQL syntax.
    return "CONVERT(0x" + value.encode("utf-8").hex() + " USING utf8mb4)" if value else "''"


def validate_dataset(dataset):
    if dataset.get("schemaVersion") != 1 or not str(dataset.get("datasetId", "")).startswith("tme-campus-"):
        raise ValueError("Unsupported dataset version or provider")
    ids = set()
    now = datetime.now(timezone.utc)
    categories = {x["id"] for x in dataset["categories"]}
    profiles = {x["id"] for x in dataset["profiles"]}
    for section in ("categories", "profiles", "recruitments"):
        if not 0 < len(dataset[section]) <= 100:
            raise ValueError("Unexpected dataset size")
        for item in dataset[section]:
            identifier, value = item["id"], item["value"]
            if not identifier.startswith(PREFIX) or len(identifier) > 80 or identifier in ids:
                raise ValueError("Invalid or duplicate managed identifier")
            ids.add(identifier)
            if section == "categories":
                if not value.get("name") or value.get("parentId"):
                    raise ValueError("Expected a named root category")
                continue
            if not value.get("title") or value["categoryId"] not in categories or not 1 <= len(value["requirements"]) <= 6:
                raise ValueError("Incomplete posting or unknown category")
            e = value["sourceEvidence"]
            retrieved, review = (datetime.fromisoformat(e[k].replace("Z", "+00:00")) for k in ("retrievedAt", "reviewAfter"))
            source = urlparse(value["sourceUrl"])
            if e["provider"] != PROVIDER or source.scheme != "https" or source.netloc != "join.tencentmusic.com" or source.path != "/campus/post-details/":
                raise ValueError("Unsupported official source")
            if not re.fullmatch(r"[a-f0-9]{64}", e["contentHash"]) or retrieved > now + timedelta(minutes=5) or not retrieved < review <= retrieved + timedelta(days=7) or review <= now:
                raise ValueError("Expired or invalid source verification; collect fresh data")
            if value["validUntil"] is not None:
                raise ValueError("This source does not publish an application deadline")
            if section == "recruitments" and (value["directionId"] not in profiles or value["status"] != "ACTIVE" or not value["company"] or not e["cities"] or parse_qs(source.query).get("id") != [value["sourceKey"]]):
                raise ValueError("Invalid recruitment relationship or source ID")
            if section == "profiles" and value["status"] != "PUBLISHED":
                raise ValueError("Expected a reviewed public direction")
            for requirement in value["requirements"]:
                if not requirement.get("key") or not requirement.get("sourceQuote") or requirement["group"] not in ("CORE", "BONUS"):
                    raise ValueError("Requirement is missing its evidence")


def import_plan(dataset, existing):
    statements = ["START TRANSACTION;"]
    counts = {"created": 0, "updated": 0, "skipped": 0}
    for section, kind in [("categories", "CATEGORY"), ("profiles", "PROFILE"), ("recruitments", "RECRUITMENT")]:
        for item in dataset[section]:
            identifier, value = item["id"], item["value"]
            if not identifier.startswith(PREFIX) or len(identifier) > 80:
                raise ValueError("Import ID outside managed C namespace")
            payload = json.dumps(value, ensure_ascii=False, separators=(",", ":"))
            marker_id = "import-" + identifier
            old, marker = existing.get((kind, identifier)), existing.get(("IMPORT", marker_id))
            if old and (not marker or marker[1].get("resourceRevision") != old[0]):
                counts["skipped"] += 1  # A human edit or unmanaged record always wins.
                continue
            if old and old[1] == value:
                counts["skipped"] += 1
                continue
            revision = old[0] + 1 if old else 1
            where = "kind=" + sql_text(kind) + " AND id=" + sql_text(identifier) + " AND owner_id='PUBLIC'"
            if old:
                statements.append("UPDATE jobs_document SET payload=" + sql_text(payload) + ",revision=revision+1,updated_at=UTC_TIMESTAMP(6) WHERE " + where + " AND revision=" + str(old[0]) + ";")
                counts["updated"] += 1
            else:
                statements.append("INSERT INTO jobs_document(kind,id,owner_id,revision,payload,updated_at) VALUES(" + sql_text(kind) + "," + sql_text(identifier) + ",'PUBLIC',1," + sql_text(payload) + ",UTC_TIMESTAMP(6)) ON DUPLICATE KEY UPDATE id=id;")
                counts["created"] += 1
            mark = sql_text(json.dumps(dict(resourceRevision=revision, datasetId=dataset["datasetId"]), separators=(",", ":")))
            # Only advance the marker if the optimistic write really produced our payload.
            statements.append("INSERT INTO jobs_document(kind,id,owner_id,revision,payload,updated_at) SELECT 'IMPORT'," + sql_text(marker_id) + ",'PUBLIC',1," + mark + ",UTC_TIMESTAMP(6) FROM jobs_document AS imported_resource WHERE " + where + " AND revision=" + str(revision) + " AND payload=CAST(" + sql_text(payload) + " AS JSON) ON DUPLICATE KEY UPDATE payload=" + mark + ",revision=jobs_document.revision+1,updated_at=UTC_TIMESTAMP(6);")
    statements.append("COMMIT;")
    return "\n".join(statements), counts


def import_mysql(dataset, repo):
    validate_dataset(dataset)
    values = {}
    for line in (repo / ".env").read_text(encoding="utf-8-sig").splitlines():
        if line.startswith(("DB_URL=", "DB_USER=", "DB_PASSWORD=")):
            key, value = line.split("=", 1); values[key] = value
    connection = re.fullmatch(r"jdbc:mysql://(127\.0\.0\.1|localhost):(\d+)/job_assistant(?:\?.*)?", values.get("DB_URL", ""))
    if not connection or not values.get("DB_USER") or not values.get("DB_PASSWORD"):
        raise ValueError("A local job_assistant database and credentials are required in .env")
    mysql = shutil.which("mysql") or r"C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe"
    command = [mysql, "--protocol=TCP", "--host=" + connection[1], "--port=" + connection[2], "--user=" + values["DB_USER"],
               "--database=job_assistant", "--default-character-set=utf8mb4", "--batch", "--raw", "--skip-column-names"]
    environment = dict(os.environ, MYSQL_PWD=values["DB_PASSWORD"])
    def run(sql):
        result = subprocess.run(command, input=sql, capture_output=True, encoding="utf-8", env=environment)
        if result.returncode:
            code = re.search(r"ERROR (\d+)", result.stderr)
            raise RuntimeError("MySQL operation failed (" + (code[1] if code else "unknown") + "); transaction rolled back; no credentials or query payload are printed")
        return result.stdout
    output = run("SELECT kind,id,revision,HEX(payload) FROM jobs_document WHERE owner_id='PUBLIC' AND (id LIKE 'public-tme-%' OR (kind='IMPORT' AND id LIKE 'import-public-tme-%')); ")
    existing = {}
    for line in output.splitlines():
        kind, identifier, revision, payload = line.split("\t")
        existing[(kind, identifier)] = (int(revision), json.loads(bytes.fromhex(payload)))
    plan, counts = import_plan(dataset, existing)
    run(plan)
    print("Write plan executed (stored totals follow):", json.dumps(counts), flush=True)
    print("Stored C records:", run("SELECT kind,COUNT(*) FROM jobs_document WHERE owner_id='PUBLIC' AND id LIKE 'public-tme-%' GROUP BY kind;").strip(), flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, default=Path(__file__).parent / "data" / "public-jobs.json")
    parser.add_argument("--import-mysql", action="store_true")
    parser.add_argument("--from-file", type=Path, help="Import a previously reviewed file without another network fetch")
    args = parser.parse_args()
    dataset = json.loads(args.from_file.read_text(encoding="utf-8")) if args.from_file else collect()
    validate_dataset(dataset)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(dataset, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("Dataset:", {key: len(dataset[key]) for key in ("categories", "profiles", "recruitments")}, flush=True)
    if args.import_mysql:
        import_mysql(dataset, Path(__file__).resolve().parents[3])


if __name__ == "__main__":
    import sys
    sys.stdout.reconfigure(encoding="utf-8")
    main()
