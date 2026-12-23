"""Client giả cho kiểm thử và chạy thử (không gọi mạng, không cần khóa).
`responder` là hàm (system, user, schema, tag) -> str | dict | Exception, hoặc danh sách trả lần lượt.
Token được ước lượng thô (ký tự/4) CHỈ để mã đếm chi phí chạy được; số này KHÔNG phải số đo thật."""
from __future__ import annotations

import json
from typing import Callable

from .client import Budget, LLMClient, LLMResponse


class FakeClient(LLMClient):
    model = "fake"

    def __init__(self, responder: Callable | list | None = None, budget: Budget | None = None):
        super().__init__(budget)
        self.responder = responder
        self.requests: list[dict] = []
        self._i = 0

    def _call(self, system, user, schema, temperature, max_tokens):
        tag = getattr(self, "_next_tag", "misc")
        req = dict(system=system, user=user, schema=schema, temperature=temperature, max_tokens=max_tokens)
        self.requests.append(req)
        r = self.responder
        if isinstance(r, list):
            out = r[min(self._i, len(r) - 1)]
            self._i += 1
        elif callable(r):
            out = r(system, user, schema)
        else:
            out = "{}"
        if isinstance(out, Exception):
            raise out
        text = out if isinstance(out, str) else json.dumps(out, ensure_ascii=False)
        return LLMResponse(text=text, prompt_tokens=(len(system) + len(user)) // 4, completion_tokens=len(text) // 4, finish_reason="STOP"), 0

    def generate(self, system, user, schema=None, temperature=0.0, max_tokens=2048, tag="misc"):
        self._next_tag = tag
        return super().generate(system, user, schema, temperature, max_tokens, tag)
