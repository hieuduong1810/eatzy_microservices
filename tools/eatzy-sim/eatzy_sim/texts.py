"""Sinh văn bản đánh giá và phản hồi của chủ quán bằng mẫu (không dùng LLM).
Mỗi ý có nhiều cách nói; sinh viên viết không dấu / teencode; gia đình viết dài hơn.
Có thể thay bằng LLM sau (file 03 mục 5); văn bản mẫu dùng để kiểm thử toàn pipeline, không dùng để đo bộ trích xuất."""
import re, unicodedata

NEG = {  # (aspect, issue_code) -> các cách nói
    ("PACKAGING", "SAUCE_SPILL"): ["sốt đổ hết ra túi", "nước sốt tràn ra ngoài lênh láng", "hộp không kín, đổ hết sốt", "túi ướt nhẹp vì sốt chảy", "mở ra thấy sốt đổ lem nhem"],
    ("PACKAGING", "BOX_DAMAGED"): ["hộp bị móp méo", "đóng gói sơ sài, hộp rách", "bao bì cẩu thả"],
    ("TASTE", "BLAND"): ["nước dùng nhạt quá", "ăn nhạt nhẽo không đậm đà", "vị nhạt, không giống lần trước", "nêm nếm chưa vừa, nhạt", "hơi nhạt so với trước"],
    ("TASTE", "TOO_SALTY"): ["mặn quá trời", "sườn mặn chát", "ăn mặn không nuốt nổi", "nước mắm mặn hơn bình thường", "mặn, uống hết chai nước"],
    ("TASTE", "TOO_SPICY"): ["cay xé lưỡi", "cay quá mức", "sốt cay không chịu nổi"],
    ("DELIVERY", "LATE"): ["giao trễ gần một tiếng", "chờ quá lâu mới có đồ", "giao hàng chậm", "đợi hơn 40 phút", "trễ giờ nghỉ trưa luôn"],
    ("DELIVERY", "COLD_FOOD"): ["đồ nguội ngắt khi tới", "nhận đồ lạnh tanh", "tới nơi nguội hết rồi"],
    ("PORTION", "SMALL"): ["phần ăn ít", "so với giá thì hơi ít", "ít hơn hẳn trước đây", "phần nhỏ xíu"],
    ("PRICE", "EXPENSIVE"): ["giá hơi cao", "mắc so với chất lượng", "đắt hơn quán khác"],
    ("SERVICE", "RUDE"): ["nhân viên trả lời cộc lốc", "thái độ không tốt", "gọi hỏi mà không ai nghe máy"],
    ("FRESHNESS", "NOT_FRESH"): ["đồ không tươi", "có mùi lạ", "rau héo, thịt không tươi"],
    ("WRONG_ITEM", "MISSING_ITEM"): ["thiếu món mình đặt", "giao thiếu một phần", "lấy nhầm món"],
    ("HYGIENE", "DIRTY"): ["thấy có sợi tóc trong đồ ăn", "vệ sinh chưa tốt"],
}
POS = {
    "TASTE": ["ngon", "vị rất vừa miệng", "đậm đà", "ăn ghiền luôn", "nêm nếm chuẩn", "ngon xuất sắc"],
    "PORTION": ["phần ăn đầy đặn", "no căng bụng", "nhiều quá trời", "phần vừa đủ, hợp giá"],
    "PRICE": ["giá hợp lý", "giá sinh viên", "rẻ mà ngon", "đáng đồng tiền"],
    "FRESHNESS": ["đồ tươi", "rau sạch tươi ngon", "nguyên liệu tươi"],
    "DELIVERY": ["giao nhanh", "giao hàng đúng giờ", "đồ còn nóng hổi"],
    "PACKAGING": ["đóng gói cẩn thận", "hộp gọn gàng, không đổ"],
    "SERVICE": ["nhân viên nhiệt tình", "quán trả lời rất lịch sự"],
}
SHORT = ["ngon", "ok", "tạm được", "ổn", "5 sao", "ngon lắm", "bình thường"]
SPAM = ["haha", "test", "...", "quảng cáo shop khác nè", "mua 1 tặng 1 ib zalo"]
INTRO_STUDENT = ["", "", "ad ơi ", "shop ơi ", "mn ơi ", "nói chung là "]
OUTRO_NEG = ["", " thất vọng ghê", " lần sau chắc không đặt nữa", " mong shop khắc phục", " tiếc ghê", ""]
OUTRO_POS = ["", " sẽ ủng hộ tiếp", " 5 sao nhé", " cảm ơn shop", "", " recommend nha"]

_TEEN = [("không", "ko"), ("được", "dc"), ("quá", "wá"), ("rất", "rát"), ("shop", "sop"), ("với", "vs")]


def strip_accents(s):
    s = unicodedata.normalize("NFD", s.replace("đ", "d").replace("Đ", "D"))
    return "".join(c for c in s if unicodedata.category(c) != "Mn")


def _persona(text, group, rng):
    if group == "student":
        if rng.random() < 0.3:
            text = strip_accents(text)
        if rng.random() < 0.25:
            for a, b in _TEEN:
                text = re.sub(rf"\b{a}\b", b, text)
        if rng.random() < 0.3:
            text += rng.choice(["!!", "!!!", " :(", " ^^", " huhu", ""]) if "tệ" in text or "nhạt" in text else rng.choice(["!", "!!", " ^^", ""])
    elif group == "family" and rng.random() < 0.5:
        text += ". Gia đình mình đặt khá thường xuyên."
    return text.strip()


def review_text(aspects, dishes, group, rng, rating):
    """aspects: list[(aspect, polarity, code)]. Trả về (text|None, kind)."""
    u = rng.random()
    if u < 0.15:
        return None, "empty"
    if u < 0.20:
        return rng.choice(SHORT if rating >= 3 else ["tệ", "dở", "không ngon"]), "short"
    if u < 0.23:
        return rng.choice(SPAM), "spam"
    parts = []
    dish = rng.choice(dishes) if dishes else "món"
    if rng.random() < 0.3:
        dish = dish.lower().replace("gà sốt cay", "gà cay") if rng.random() < 0.3 else dish
    for asp, pol, code in aspects:
        if pol == "negative":
            parts.append(rng.choice(NEG[(asp, code)]))
        else:
            parts.append(rng.choice(POS.get(asp, ["ổn"])))
    if not parts:
        parts = [rng.choice(POS["TASTE"])] if rating >= 4 else ["bình thường thôi"]
    rng.shuffle(parts)
    glue = rng.choice([", ", " nhưng ", ", còn "]) if len({p for _, p, _ in aspects}) > 1 else ", "
    body = glue.join(parts)
    neg = rating <= 3
    intro = rng.choice(INTRO_STUDENT) if group == "student" else ""
    text = f"{intro}{dish} {body}{rng.choice(OUTRO_NEG if neg else OUTRO_POS)}"
    return _persona(text[0].upper() + text[1:] if group != "student" else text, group, rng), "full"


REPLY_NEG = {
    "formal": ["Chào bạn, Eatzy-quán xin lỗi vì trải nghiệm chưa tốt lần này. Chúng tôi đã ghi nhận phản hồi và sẽ cải thiện. Rất mong được phục vụ bạn lần sau.",
               "Cảm ơn bạn đã góp ý. Chúng tôi xin lỗi và sẽ kiểm tra lại quy trình để khắc phục vấn đề này."],
    "friendly": ["Dạ quán xin lỗi bạn nhiều nha 🙏 Quán đã ghi nhận và sẽ chỉnh lại liền. Mong bạn cho quán cơ hội phục vụ lại nha!",
                 "Cảm ơn bạn đã nói thẳng cho quán biết ạ. Quán xin lỗi và sẽ sửa ngay, lần sau bạn ghé quán tặng thêm một phần nhỏ nha!"],
    "casual": ["Xin lỗi bạn nha, quán sẽ sửa liền. Lần sau bạn ghé quán bù lại nè!", "Quán nhận lỗi, cảm ơn bạn đã góp ý. Hẹn bạn đơn sau nha!"],
}
REPLY_POS = {
    "formal": ["Cảm ơn bạn đã tin tưởng và đánh giá. Rất mong được phục vụ bạn lần sau."],
    "friendly": ["Cảm ơn bạn nhiều nha 💚 Quán rất vui vì bạn thích ạ!", "Dạ cảm ơn bạn, hẹn gặp lại bạn ở đơn sau nha!"],
    "casual": ["Cảm ơn bạn nha! Ủng hộ quán tiếp nhé!", "Thanks bạn, hẹn đơn sau!"],
}
