"""Build a fictional text PDF; uses local authoring tools, not application dependencies."""
from pathlib import Path
import argparse
from reportlab.pdfgen import canvas
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.lib.colors import HexColor
from pypdf import PdfReader


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--font", required=True, help="Local Chinese TrueType font or TTC")
    args = parser.parse_args()
    root = Path(__file__).resolve().parent
    target = root / "fixtures" / "fictional-course-project.pdf"
    target.parent.mkdir(parents=True, exist_ok=True)
    pdfmetrics.registerFont(TTFont("FixtureChinese", args.font, subfontIndex=0))
    pdf = canvas.Canvas(str(target), pagesize=(595.28, 841.89), invariant=1)
    pdf.setTitle("Fictional course project resume - B acceptance fixture")
    pdf.setAuthor("Job Hunting Assistant module B")
    pdf.setFillColor(HexColor("#f4f7fb"))
    pdf.rect(0, 714, 595.28, 127, fill=1, stroke=0)
    pdf.setFillColor(HexColor("#173855")); pdf.setFont("FixtureChinese", 24)
    pdf.drawString(48, 780, "虚构简历验收样本")
    pdf.setFont("FixtureChinese", 11); pdf.setFillColor(HexColor("#526779"))
    pdf.drawString(48, 751, "全部资料为测试用途，不代表真实个人。")
    y = 670

    def line(text, size=12, gap=28):
        nonlocal y
        pdf.setFont("FixtureChinese", size); pdf.setFillColor(HexColor("#243b50"))
        pdf.drawString(48, y, text); y -= gap

    def heading(text):
        nonlocal y
        y -= 22
        line(text, size=16, gap=30)
        pdf.setStrokeColor(HexColor("#c7d8e8")); pdf.line(48, y + 14, 546, y + 14)

    line("姓名：虚构同学")
    line("邮箱：student@example.invalid")
    heading("教育背景")
    line("示例大学 软件工程本科")
    line("2023-09 至 2027-06")
    heading("课程项目")
    line("课程选课系统")
    line("负责前端页面。")
    line("原文未提供技术栈、实习经历和量化成果。")
    pdf.showPage(); pdf.save()
    reader = PdfReader(target)
    text = "\n".join(page.extract_text() or "" for page in reader.pages)
    assert len(reader.pages) == 1 and not reader.is_encrypted
    for expected in ["虚构同学", "student@example.invalid", "教育背景", "课程项目", "负责前端页面。"]:
        assert expected in text, f"Missing extractable text: {expected}"
    assert not any(stack in text for stack in ["Vue", "React", "JavaScript"])
    print(f"Fictional text PDF verified: {target}")


if __name__ == "__main__":
    main()
