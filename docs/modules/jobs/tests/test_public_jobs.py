import importlib.util
import json
from pathlib import Path
import unittest
from unittest.mock import patch
from io import BytesIO
from datetime import datetime, timedelta, timezone

spec = importlib.util.spec_from_file_location("public_jobs", Path(__file__).resolve().parents[1] / "collect_public_jobs.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class PublicJobsTests(unittest.TestCase):
    def test_transient_network_failure_has_only_one_bounded_retry(self):
        with patch.object(module, "urlopen", side_effect=[module.URLError("temporary timeout"), BytesIO(b'{"code":"200","data":{"items":[]}}')]) as request, patch.object(module.time, "sleep"):
            self.assertEqual(module.fetch_json("/uc-job/list?page=1"), dict(items=[]))
            self.assertEqual(request.call_count, 2)

    def test_http_access_restrictions_are_not_retried(self):
        failure = module.HTTPError(module.BASE, 403, "restricted", None, None)
        with patch.object(module, "urlopen", side_effect=failure) as request:
            with self.assertRaises(module.HTTPError):
                module.fetch_json("/uc-job/list?page=1")
            self.assertEqual(request.call_count, 1)

    def dataset(self):
        return dict(datasetId="tme-campus-test", categories=[dict(id="public-tme-category", value=dict(name="测试分类", parentId=""))], profiles=[], recruitments=[])

    def test_alternative_languages_are_not_all_hard_requirements(self):
        result = module.extract_requirements("熟悉C++/Java任一编程语言，熟悉数据结构；有Python经验优先。")
        by_key = {x["key"]: x for x in result}
        self.assertIn("programming_language", by_key)
        self.assertNotIn("java", by_key)
        self.assertNotIn("cpp", by_key)
        self.assertEqual(by_key["python"]["group"], "BONUS")
        self.assertEqual(by_key["data_structures"]["group"], "CORE")

    def test_required_language_and_preferred_experience_remain_distinct(self):
        result = module.extract_requirements("至少掌握一种编程语言，有C++/Java开发经验优先。")
        self.assertEqual(result[0]["key"], "programming_language")
        self.assertEqual(result[0]["group"], "CORE")
        self.assertEqual(module.extract_requirements("这是一段没有支持能力词的说明"), [])

    def test_source_dates_and_unknown_deadline_are_preserved(self):
        now = datetime.now(timezone.utc)
        detail = dict(id="12186", name="测试职位", requirement="本科及以上学历，熟悉数据结构。", duty="测试职责",
                      work_city=[dict(label="深圳市"), dict(label="北京市")], job_type=20, job_type_descr="实习生", date="2024-08-05")
        posting = module.make_posting(detail, module.ROLES[0], now)
        self.assertIsNone(posting["validUntil"])
        self.assertEqual(posting["sourceEvidence"]["publishedDate"], "2024-08-05")
        self.assertEqual(posting["sourceEvidence"]["reviewAfter"], module.iso(now + timedelta(days=7)))
        self.assertIn("非完整 JD", posting["rawJd"])
        self.assertNotIn(detail["duty"], posting["rawJd"])

    def test_identical_reimport_is_a_noop(self):
        data = self.dataset(); identifier = data["categories"][0]["id"]; value = data["categories"][0]["value"]
        existing = {("CATEGORY", identifier): (1, value), ("IMPORT", "import-" + identifier): (1, dict(resourceRevision=1))}
        sql, counts = module.import_plan(data, existing)
        self.assertEqual(counts, dict(created=0, updated=0, skipped=1))
        self.assertNotIn("UPDATE jobs_document", sql)

    def test_manual_edits_and_unmanaged_records_are_never_overwritten(self):
        data = self.dataset(); identifier = data["categories"][0]["id"]
        for marker in [None, (1, dict(resourceRevision=1))]:
            existing = {("CATEGORY", identifier): (2, dict(name="人工修改", parentId=""))}
            if marker:
                existing[("IMPORT", "import-" + identifier)] = marker
            sql, counts = module.import_plan(data, existing)
            self.assertEqual(counts["skipped"], 1)
            self.assertNotIn("INSERT INTO", sql)

    def test_managed_refresh_is_optimistic_and_sql_text_is_encoded(self):
        data = self.dataset(); item = data["categories"][0]; identifier = item["id"]
        item["value"]["name"] = "'); DROP TABLE account_user; --"
        existing = {("CATEGORY", identifier): (3, dict(name="旧内容", parentId="")), ("IMPORT", "import-" + identifier): (2, dict(resourceRevision=3))}
        sql, counts = module.import_plan(data, existing)
        self.assertEqual(counts["updated"], 1)
        self.assertIn("AND revision=3", sql)
        self.assertIn("AND revision=4 AND payload=CAST(", sql)
        self.assertNotIn("DROP TABLE", sql)
        self.assertNotIn("account_user", sql)
        self.assertTrue(sql.startswith("START TRANSACTION;"))
        self.assertTrue(sql.endswith("COMMIT;"))


if __name__ == "__main__":
    unittest.main()
