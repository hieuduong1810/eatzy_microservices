"""Route LLM của Advisor (CH3, CH4). Xác thực JWT như các route cũ; chưa có khóa thì 503 kèm thông báo rõ."""
import logging

from fastapi import APIRouter, Body, Depends, HTTPException

from . import auth, db
from .english import Lang
from .llm import Budget, LLMError, LLMUnavailable, agents, extract, get_client
from .llm.tools import clean

log = logging.getLogger("advisor.llm")
router = APIRouter(prefix="/api/v1/ai/advisor", tags=["advisor-llm"])
NO_KEY = "The advisor has no language model: set GOOGLE_API_KEY (or GEMINI_API_KEY) for eatzy-ai-service."


def llm_client():
    """Phụ thuộc FastAPI (ghi đè được khi kiểm thử). Mỗi request một client riêng nên hạn mức và sổ chi phí tách biệt."""
    try:
        return get_client(Budget(max_calls=24, max_total_tokens=80_000))
    except LLMUnavailable:
        raise HTTPException(503, NO_KEY) from None


@router.post("/chat/llm")
def chat_llm(body: dict = Body(...), lang: Lang = "vi", me=Depends(auth.current_restaurant), client=Depends(llm_client)):
    msg = (body.get("message") or "").strip()
    if not msg:
        raise HTTPException(400, "Write a question")
    if len(msg) > 1000:
        raise HTTPException(400, "This question is too long (at most 1000 characters)")
    mode = body.get("mode", "single")  # CH4: một tác tử đúng ngang đa tác tử mà tốn nửa số token và nhanh gần ba lần (docs/ai-advisor/20, mục 6.4)
    if mode not in ("multi", "single"):
        raise HTTPException(400, "mode must be multi or single")
    use_critic = bool(body.get("critic", True))
    fn = agents.run_multi if mode == "multi" else agents.run_single
    try:
        out = fn(client, me["restaurant_id"], msg, use_critic, me["restaurant_name"], lang=lang)
    except LLMError as e:
        log.warning("chat/llm lỗi: %s", type(e).__name__)
        raise HTTPException(502, "The language model does not answer right now. Please try again later") from None
    out["critic"].pop("initial_answer", None)  # bản nháp có thể chứa số sai: không gửi cho máy khách
    out.pop("tool_results", None)  # kết quả công cụ có thể dài; đã nằm trong trace/tools
    return clean(out)


@router.post("/reviews/extract-llm")
def extract_llm(body: dict = Body(default={}), me=Depends(auth.current_restaurant), client=Depends(llm_client)):
    """Trích xuất khía cạnh/vấn đề/cảm xúc bằng LLM cho các đánh giá CỦA QUÁN MÌNH (review_ids) hoặc các đánh giá có chữ gần nhất (limit)."""
    limit = min(max(int(body.get("limit", 20) or 20), 1), 50)
    ids = [int(i) for i in (body.get("review_ids") or [])][:50]
    if ids:
        marks = ",".join(f":i{n}" for n in range(len(ids)))
        df = db.q(f"select id, rating, comment from eatzy_interaction_db.reviews where restaurant_id=:r and review_target='restaurant' and id in ({marks})",
                  r=me["restaurant_id"], **{f"i{n}": v for n, v in enumerate(ids)})
    else:
        df = db.q("select id, rating, comment from eatzy_interaction_db.reviews where restaurant_id=:r and review_target='restaurant' and comment is not null and comment<>'' order by created_at desc limit :n",
                  r=me["restaurant_id"], n=limit)
    items = [dict(id=int(r.id), rating=int(r.rating), comment=r.comment) for r in df.itertuples() if r.comment]
    results, stats = extract.extract_reviews(client, items, few_shot=bool(body.get("few_shot", False)))
    return clean(dict(results=results, stats=stats, usage=client.report()))
