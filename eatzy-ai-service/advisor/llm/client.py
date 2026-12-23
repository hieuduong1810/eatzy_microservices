"""Client Gemini qua REST (httpx, đồng bộ) cho CH3/CH4: timeout, thử lại, hạn mức, ghi token và chi phí ước tính.
Giao diện chung `LLMClient.generate(...)` để thay bằng FakeClient khi kiểm thử. Tài liệu API:
https://ai.google.dev/api/generate-content  (chưa gọi thật trong repo này vì chưa có khóa; xem docs/ai-advisor/20)."""
from __future__ import annotations

import json
import logging
import os
import random
import threading
import time
from dataclasses import dataclass, field

import httpx

from .. import config

log = logging.getLogger("advisor.llm")
ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/{model}:generateContent"
RETRY_STATUS = {408, 429, 500, 502, 503, 504}


class LLMError(Exception):
    """Lỗi gọi LLM (mạng, trạng thái HTTP, phản hồi hỏng)."""


class LLMUnavailable(LLMError):
    """Chưa cấu hình khóa API."""


class BudgetExceeded(LLMError):
    """Vượt hạn mức số lần gọi hoặc số token của một lượt chạy."""


@dataclass
class Usage:
    calls: int = 0
    prompt_tokens: int = 0
    completion_tokens: int = 0
    retries: int = 0
    cost_usd: float = 0.0
    latency_s: float = 0.0

    @property
    def total_tokens(self) -> int:
        return self.prompt_tokens + self.completion_tokens

    def add(self, o: "Usage") -> None:
        for f in ("calls", "prompt_tokens", "completion_tokens", "retries", "cost_usd", "latency_s"):
            setattr(self, f, getattr(self, f) + getattr(o, f))

    def as_dict(self) -> dict:
        return dict(calls=self.calls, prompt_tokens=self.prompt_tokens, completion_tokens=self.completion_tokens,
                    total_tokens=self.total_tokens, retries=self.retries, cost_usd=round(self.cost_usd, 6), latency_s=round(self.latency_s, 3))


@dataclass
class LLMResponse:
    text: str
    prompt_tokens: int = 0
    completion_tokens: int = 0
    finish_reason: str | None = None
    raw: dict | None = field(default=None, repr=False)


@dataclass
class Budget:
    """Hạn mức cho MỘT lượt chạy (một câu hỏi, một lô trích xuất). Đặt None để bỏ giới hạn."""
    max_calls: int | None = 24
    max_total_tokens: int | None = 80_000


def price_per_million() -> tuple[float, float]:
    """USD cho 1 triệu token (vào, ra). Giá chỉ là ƯỚC TÍNH, đặt lại bằng LLM_PRICE_IN_PER_M / LLM_PRICE_OUT_PER_M theo bảng giá hiện hành."""
    return float(os.getenv("LLM_PRICE_IN_PER_M", "0.30")), float(os.getenv("LLM_PRICE_OUT_PER_M", "2.50"))


class LLMClient:
    """Lớp cơ sở: giữ sổ ghi chi phí (theo `tag` của từng bước) và kiểm hạn mức. Lớp con cài `_call`."""
    model = "abstract"

    def __init__(self, budget: Budget | None = None):
        self.budget = budget or Budget()
        self.usage = Usage()
        self.by_tag: dict[str, Usage] = {}
        self._lock = threading.Lock()

    def _call(self, system: str, user: str, schema: dict | None, temperature: float, max_tokens: int) -> tuple[LLMResponse, int]:
        raise NotImplementedError

    def generate(self, system: str, user: str, schema: dict | None = None, temperature: float = 0.0, max_tokens: int = 2048, tag: str = "misc") -> LLMResponse:
        with self._lock:
            b = self.budget
            if b.max_calls is not None and self.usage.calls >= b.max_calls:
                raise BudgetExceeded(f"Vượt hạn mức {b.max_calls} lần gọi LLM")
            if b.max_total_tokens is not None and self.usage.total_tokens >= b.max_total_tokens:
                raise BudgetExceeded(f"Vượt hạn mức {b.max_total_tokens} token")
        t0 = time.monotonic()
        resp, retries = self._call(system, user, schema, temperature, max_tokens)
        pin, pout = price_per_million()
        u = Usage(calls=1, prompt_tokens=resp.prompt_tokens, completion_tokens=resp.completion_tokens, retries=retries,
                  cost_usd=(resp.prompt_tokens * pin + resp.completion_tokens * pout) / 1e6, latency_s=time.monotonic() - t0)
        with self._lock:
            self.usage.add(u)
            self.by_tag.setdefault(tag, Usage()).add(u)
        log.info("llm_call tag=%s model=%s in=%s out=%s retries=%s cost_usd=%.6f latency=%.2fs", tag, self.model, u.prompt_tokens, u.completion_tokens, retries, u.cost_usd, u.latency_s)
        return resp

    def report(self) -> dict:
        return dict(model=self.model, total=self.usage.as_dict(), by_step={k: v.as_dict() for k, v in self.by_tag.items()},
                    note="chi phí là ước tính theo đơn giá cấu hình (LLM_PRICE_IN_PER_M/LLM_PRICE_OUT_PER_M)")


class GeminiClient(LLMClient):
    def __init__(self, api_key: str | None = None, model: str | None = None, budget: Budget | None = None, timeout: float | None = None,
                 max_retries: int = 5, transport: httpx.BaseTransport | None = None, sleep=time.sleep):
        super().__init__(budget)
        self.api_key = api_key or config.GEMINI_KEY
        if not self.api_key:
            raise LLMUnavailable("Chưa cấu hình GOOGLE_API_KEY (hoặc GEMINI_API_KEY) cho eatzy-ai-service")
        self.model = model or config.GEMINI_MODEL
        self.timeout = timeout or float(os.getenv("LLM_TIMEOUT_S", "45"))
        self.max_retries = max_retries
        self._http = httpx.Client(timeout=httpx.Timeout(self.timeout, connect=10.0), transport=transport)
        self._sleep = sleep

    def close(self) -> None:
        self._http.close()

    def _body(self, system, user, schema, temperature, max_tokens) -> dict:
        gen = {"temperature": temperature, "maxOutputTokens": max_tokens}
        if schema is not None:
            gen.update(responseMimeType="application/json", responseSchema=schema)
        tb = os.getenv("GEMINI_THINKING_BUDGET")  # tùy chọn: 0 để tắt "suy nghĩ" của gemini-2.5-flash (tiết kiệm token)
        if tb not in (None, ""):
            gen["thinkingConfig"] = {"thinkingBudget": int(tb)}
        return {"systemInstruction": {"parts": [{"text": system}]}, "contents": [{"role": "user", "parts": [{"text": user}]}], "generationConfig": gen}

    def _call(self, system, user, schema, temperature, max_tokens):
        gap = float(os.getenv("LLM_MIN_INTERVAL_S", "0")) - (time.monotonic() - getattr(self, "_last", 0.0))  # giãn nhịp gọi để tránh vượt hạn mức
        if gap > 0:
            self._sleep(gap)
        self._last = time.monotonic()
        body, retries = self._body(system, user, schema, temperature, max_tokens), 0
        last: Exception | None = None
        for attempt in range(self.max_retries + 1):
            try:
                r = self._http.post(ENDPOINT.format(model=self.model), headers={"x-goog-api-key": self.api_key}, json=body)
            except (httpx.TimeoutException, httpx.TransportError) as e:
                last = LLMError(f"Lỗi mạng khi gọi Gemini: {type(e).__name__}")
            else:
                if r.status_code == 200:
                    return self._parse(r), retries
                last = LLMError(f"Gemini trả HTTP {r.status_code}")
                if r.status_code not in RETRY_STATUS:
                    raise last  # 400/401/403: thử lại vô ích; không in thân phản hồi để khỏi lộ dữ liệu
            if attempt < self.max_retries:
                retries += 1
                delay = min(40.0, 2.0 * 2 ** attempt) + random.random() * 0.5
                log.warning("Gemini lỗi tạm thời, thử lại lần %s sau %.1fs: %s", retries, delay, last)
                self._sleep(delay)
        raise last or LLMError("Gemini không phản hồi")

    @staticmethod
    def _parse(r: httpx.Response) -> LLMResponse:
        try:
            j = r.json()
            cand = j["candidates"][0]
            text = "".join(p.get("text", "") for p in cand.get("content", {}).get("parts", []))
            um = j.get("usageMetadata", {})
            out = int(um.get("candidatesTokenCount", 0)) + int(um.get("thoughtsTokenCount", 0))  # token "suy nghĩ" tính tiền như token ra
            return LLMResponse(text=text, prompt_tokens=int(um.get("promptTokenCount", 0)), completion_tokens=out, finish_reason=cand.get("finishReason"), raw=None)
        except (KeyError, IndexError, TypeError, ValueError, json.JSONDecodeError) as e:
            raise LLMError("Gemini trả phản hồi không đúng định dạng (có thể bị chặn bộ lọc an toàn)") from e


def get_client(budget: Budget | None = None) -> GeminiClient:
    """Dựng client từ cấu hình môi trường; ném LLMUnavailable nếu chưa có khóa."""
    return GeminiClient(budget=budget)
