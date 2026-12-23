"""Tác tử phản biện BẰNG CODE (không tin LLM): đối chiếu MỌI con số trong câu trả lời với kết quả công cụ đã chạy.
Số hợp lệ nếu khớp (theo độ làm tròn đang hiển thị) một giá trị trong kết quả công cụ, hoặc bằng số đếm phần tử,
dạng phần trăm (x100), nghìn/triệu, hoặc có trong chính câu hỏi. Số không khớp bị đưa ra để sửa hoặc lược bỏ."""
from __future__ import annotations

import re

NUM = re.compile(r"\d+(?:[.,]\d+)*")
CITE = re.compile(r"\[([a-z_]+)\]")
LIST_MARK = re.compile(r"(?m)^\s*\d+[.)]\s+")


def candidates(tok: str) -> list[tuple[float, int]]:
    """Giá trị có thể của một token số tiếng Việt, kèm số chữ số thập phân hiển thị. '1.234' vừa có thể là 1234 vừa là 1,234."""
    out: list[tuple[float, int]] = []
    if re.fullmatch(r"\d{1,3}(\.\d{3})+", tok):
        out.append((float(tok.replace(".", "")), 0))
    if re.fullmatch(r"\d{1,3}(,\d{3})+", tok):
        out.append((float(tok.replace(",", "")), 0))
    if "." in tok and "," in tok:
        last = max(tok.rfind("."), tok.rfind(","))
        dec = tok[last + 1:]
        out.append((float(re.sub(r"[.,]", "", tok[:last]) + "." + dec), len(dec)))
    elif tok.count(",") == 1:
        out.append((float(tok.replace(",", ".")), len(tok.split(",")[1])))
    elif tok.count(".") == 1:
        out.append((float(tok), len(tok.split(".")[1])))
    elif tok.isdigit():
        out.append((float(tok), 0))
    elif not out:  # chuỗi lạ như 2026.12.09: tách từng phần
        for p in re.split(r"[.,]", tok):
            if p.isdigit():
                out.append((float(p), 0))
    return out


def numbers_in(text: str) -> list[str]:
    text = CITE.sub(" ", LIST_MARK.sub("", text))
    return NUM.findall(text)


def leaves(o, acc: set[float] | None = None) -> set[float]:
    """Mọi số trong kết quả công cụ: lá số, số trong chuỗi (ngày…), và số phần tử của danh sách/từ điển."""
    acc = set() if acc is None else acc
    if isinstance(o, bool) or o is None:
        return acc
    if isinstance(o, (int, float)):
        acc.add(float(o))
    elif isinstance(o, str):
        for t in NUM.findall(o):
            for v, _ in candidates(t):
                acc.add(v)
    elif isinstance(o, dict):
        acc.add(float(len(o)))
        for v in o.values():
            leaves(v, acc)
    elif isinstance(o, (list, tuple)):
        acc.add(float(len(o)))
        for v in o:
            leaves(v, acc)
    return acc


def _match(a: float, d: int, vals: set[float]) -> bool:
    tol = 0.5 * 10 ** -d + 1e-9
    return any(abs(a - v * s) <= tol for v in vals for s in (1.0, 100.0, 1e-3, 1e-6))


def verify(answer: str, tool_results: dict, question: str = "", executed: set[str] | None = None) -> dict:
    """tool_results: {tên_công_cụ: kết quả}. Trả {ok, unsupported:[token], bad_citations:[tên], checked:n}."""
    vals = set()
    for r in tool_results.values():
        leaves(r, vals)
    qvals = {v for t in NUM.findall(question or "") for v, _ in candidates(t)}
    bad, checked = [], 0
    for tok in numbers_in(answer):
        cs = candidates(tok)
        if not cs:
            continue
        checked += 1
        if not any(_match(a, d, vals) or a in qvals for a, d in cs):
            bad.append(tok)
    names = executed if executed is not None else set(tool_results)
    bad_cites = sorted({c for c in CITE.findall(answer) if c not in names})
    return dict(ok=not bad and not bad_cites, unsupported=sorted(set(bad), key=bad.index), bad_citations=bad_cites, checked=checked)


def redact(answer: str, unsupported: list[str], bad_citations: list[str]) -> tuple[str, int]:
    """Phương án cuối khi LLM sửa không được: bỏ các câu/dòng chứa số không có căn cứ; bỏ trích dẫn sai."""
    for c in bad_citations:
        answer = answer.replace(f"[{c}]", "")
    bad = set(unsupported)
    kept, removed = [], 0
    for line in answer.split("\n"):
        parts = re.split(r"(?<=[.!?])\s+", line) if len(line) > 160 else [line]
        ok_parts = []
        for p in parts:
            if bad & set(numbers_in(p)):
                removed += 1
            else:
                ok_parts.append(p)
        if ok_parts:
            kept.append(" ".join(ok_parts))
    text = "\n".join(kept).strip()
    if removed:
        text += "\n\n(Đã lược một số ý có số liệu chưa được xác minh bằng công cụ.)"
    return text, removed
