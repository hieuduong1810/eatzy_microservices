"""Tác tử phản biện BẰNG CODE (không tin LLM): đối chiếu MỌI con số trong câu trả lời với kết quả công cụ đã chạy.
Số hợp lệ nếu khớp (theo độ làm tròn đang hiển thị) một giá trị trong kết quả công cụ, hoặc số phần tử của một danh sách, hoặc có trong câu hỏi.
Chỉ đổi thang khi đơn vị viết ngay sau số cho phép: "%" thì so thêm với tỉ lệ x100, "nghìn" với phần nghìn, "triệu" với phần triệu.
Ngày tháng được so như ngày tháng, không góp ngày/tháng/năm rời vào tập số liệu. Số không khớp bị đưa ra để sửa hoặc lược bỏ."""
from __future__ import annotations

import re
from datetime import date

NUM = re.compile(r"\d+(?:[.,]\d+)*")
CITE = re.compile(r"\[([a-z_]+)\]")
LIST_MARK = re.compile(r"(?m)^\s*\d+[.)]\s+")
QUANTILE = re.compile(r"\b[qp]\d{1,2}\b", re.I)  # nhãn phân vị (q50, P90) là TÊN, không phải số liệu; không nới rộng hơn để "đ45000" vẫn bị kiểm


DATE = re.compile(r"(?<![\d.,/-])(?:(\d{4})-(\d{1,2})-(\d{1,2})|(\d{1,2})[/-](\d{1,2})(?:[/-](\d{4}))?)(?![\d/-])")
WEEKDAY = re.compile(r"\bthứ\s+[2-7]\b", re.I)  # "thứ 7" là tên ngày
CLOCK = re.compile(r"\b(\d{1,2})(?::|h)(\d{2})\b")
UNITS = [(re.compile(r"\s*(?:%|phần trăm|percent\b)", re.I), (1.0, 100.0)), (re.compile(r"\s*(?:nghìn|ngàn|k|thousand)\b", re.I), (1.0, 1e-3)), (re.compile(r"\s*(?:triệu|tr|million)\b", re.I), (1.0, 1e-6))]
DATE_WORD = re.compile(r"(ngày|tháng|năm)\s*$", re.I)


def dates_in(text: str) -> set[tuple[int, int, int | None]]:
    """(ngày, tháng, năm hoặc None) của mọi ngày viết dạng 2026-12-09, 09/12/2026 hoặc 9/12."""
    out = set()
    for y, m, d, d2, m2, y2 in DATE.findall(text):
        day, mon, yr = (int(d), int(m), int(y)) if y else (int(d2), int(m2), int(y2) if y2 else None)
        if 1 <= day <= 31 and 1 <= mon <= 12:
            out.add((day, mon, yr))
    return out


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
    text = QUANTILE.sub(" ", CITE.sub(" ", LIST_MARK.sub("", text)))
    return NUM.findall(text)


def leaves(o, acc: set[float] | None = None, dates: set | None = None) -> set[float]:
    """Mọi số trong kết quả công cụ: lá số, số trong chuỗi, và số phần tử của danh sách. Ngày tháng đi vào tập `dates` riêng."""
    acc = set() if acc is None else acc
    if isinstance(o, bool) or o is None:
        return acc
    if isinstance(o, (int, float)):
        acc.add(float(o))
    elif isinstance(o, (str, date)):
        o = str(o)
        if dates is not None:
            dates |= dates_in(o)
        for t in NUM.findall(DATE.sub(" ", o)):
            for v, _ in candidates(t):
                acc.add(v)
    elif isinstance(o, dict):
        for v in o.values():
            leaves(v, acc, dates)
    elif isinstance(o, (list, tuple)):
        acc.add(float(len(o)))
        for v in o:
            leaves(v, acc, dates)
    return acc


def _match(a: float, d: int, vals: set[float], scales=(1.0,)) -> bool:
    tol = 0.5 * 10 ** -d + 1e-9
    return any(abs(a - v * s) <= tol for v in vals for s in scales)


def split_records(o, records: dict[str, list], rest: list) -> None:
    """Tách bản ghi có tên (món, nguyên liệu) khỏi phần còn lại, để số của món này không được dùng làm bằng chứng cho món khác."""
    if isinstance(o, dict):
        name = o.get("name")
        if isinstance(name, str) and name.strip():
            records.setdefault(name.strip().casefold(), []).append({k: v for k, v in o.items() if k != "name"})
            return
        for v in o.values():
            split_records(v, records, rest)
    elif isinstance(o, (list, tuple)):
        rest.append(len(o))
        for v in o:
            split_records(v, records, rest)
    else:
        rest.append(o)


def names_in(line: str, names: list[str]) -> tuple[list[str], str]:
    """Tên bản ghi được nhắc trong dòng, và dòng đã bỏ các tên đó ("Combo gà 3 miếng" có số nhưng không phải số liệu); ưu tiên tên dài để "Trà" không khớp bên trong "Trà đào cam sả"."""
    out = []
    for n in sorted(names, key=len, reverse=True):
        rx = re.compile(rf"(?<!\w){re.escape(n)}(?!\w)", re.I)
        if rx.search(line):
            out.append(n)
            line = rx.sub(" ", line)
    return out, line


def unsupported(answer: str, vals: set[float], dates: set, records: dict[str, list] | None = None) -> tuple[list[str], int]:
    """Các con số (và ngày) trong câu trả lời không khớp dữ liệu, cùng tổng số đã kiểm.
    Dòng có nhắc tên món hoặc nguyên liệu thì số chỉ được lấy từ các bản ghi mang tên đó, hoặc từ số liệu chung của quán (`vals`)."""
    if records:
        everything = leaves([r for rs in records.values() for r in rs], set(vals))
        bad, checked = [], 0
        for line in answer.split("\n"):
            named, line = names_in(line, list(records))
            pool = leaves([r for n in named for r in records[n]], set(vals)) | {float(len(named))} if named else everything
            b, c = unsupported(line, pool, dates)
            bad, checked = bad + b, checked + c
        return bad, checked
    text = WEEKDAY.sub(" ", QUANTILE.sub(" ", CITE.sub(" ", LIST_MARK.sub("", answer))))
    text = CLOCK.sub(lambda m: m.group(1) if m.group(2) == "00" else m.group(), text)
    day_parts = {(k, v) for d, m, y in dates for k, v in (("ngày", d), ("tháng", m), ("năm", y))}
    bad, checked = [], 0

    def check_date(m):
        nonlocal checked
        got = dates_in(m.group())
        if not got:  # ví dụ "45/60" không phải ngày: để kiểm như số thường
            return m.group()
        checked += 1
        d, mo, y = next(iter(got))
        if not any((d, mo) == (a, b) and (y is None or c is None or y == c) for a, b, c in dates):
            bad.append(m.group())
        return " " * len(m.group())

    text = DATE.sub(check_date, text)
    for m in NUM.finditer(text):
        cs = candidates(m.group())
        if not cs:
            continue
        checked += 1
        word = DATE_WORD.search(text[:m.start()])
        if word and cs[0][1] == 0 and (word.group(1).lower(), int(cs[0][0])) in day_parts:
            continue
        scales = next((s for rx, s in UNITS if rx.match(text, m.end())), (1.0,))
        if not any(_match(a, d, vals, scales) for a, d in cs):
            bad.append(m.group())
    return bad, checked


def verify(answer: str, tool_results: dict, question: str = "", executed: set[str] | None = None) -> dict:
    """tool_results: {tên_công_cụ: kết quả}. Trả {ok, unsupported:[token], bad_citations:[tên], checked:n}."""
    dates: set = set()
    records: dict[str, list] = {}
    rest: list = []
    for r in tool_results.values():
        leaves(r, None, dates)  # gom mọi ngày có trong kết quả
        split_records(r, records, rest)
    vals = leaves(question or "", None, dates)
    for r in rest:
        leaves(r, vals, dates)
    bad, checked = unsupported(answer, vals, dates, records)
    names = executed if executed is not None else set(tool_results)
    bad_cites = sorted({c for c in CITE.findall(answer) if c not in names})
    return dict(ok=not bad and not bad_cites, unsupported=sorted(set(bad), key=bad.index), bad_citations=bad_cites, checked=checked)


REDACTED = "(Đã lược một số ý có số liệu chưa được xác minh bằng công cụ.)"


def redact(answer: str, wrong: list[str], bad_citations: list[str], note: str = REDACTED) -> tuple[str, int]:
    """Phương án cuối khi LLM sửa không được: bỏ các câu/dòng chứa số không có căn cứ; bỏ trích dẫn sai."""
    for c in bad_citations:
        answer = answer.replace(f"[{c}]", "")
    bad = set(wrong)
    kept, removed = [], 0
    for line in answer.split("\n"):
        parts = re.split(r"(?<=[.!?])\s+", line) if len(line) > 160 else [line]
        ok_parts = []
        for p in parts:
            if bad & (set(numbers_in(p)) | {m.group() for m in DATE.finditer(p)}):
                removed += 1
            else:
                ok_parts.append(p)
        if ok_parts:
            kept.append(" ".join(ok_parts))
    text = "\n".join(kept).strip()
    if removed:
        text += "\n\n" + note
    return text, removed
