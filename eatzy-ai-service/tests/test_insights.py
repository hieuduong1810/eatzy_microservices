import asyncio
import json
import os
import unittest
from unittest.mock import patch

os.environ["EUREKA_DISABLED"] = "true"
os.environ["GEMINI_API_KEY"] = "synthetic-test-key"
import httpx
from fastapi.testclient import TestClient
import main

class Store:
    def __init__(self): self.values, self.allowed = {}, True
    async def ping(self): return True
    async def get(self, key): return self.values.get(key)
    async def set(self, key, value, ex=None): self.values[key] = value
    async def eval(self, *args): return int(self.allowed)

class InsightsTests(unittest.TestCase):
    def setUp(self):
        self.role, self.owner, self.calls = "RESTAURANT", 1, 0
        self.areas, self.access = None, None
        self.reviews = [{"id": 9, "comment": "Good food", "rating": 5}]
        self.analysis = {"summary": "Tốt", "strengths": ["Món ăn ngon"], "improvements": [], "actions": []}
        self.store = Store()
        async def client():
            async with httpx.AsyncClient(transport=httpx.MockTransport(self.upstream)) as value: yield value
        main.app.dependency_overrides[main.http_client] = client
        main.app.dependency_overrides[main.store] = lambda: self.store
        self.client_context = TestClient(main.app)
        self.client = self.client_context.__enter__()
    def tearDown(self):
        self.client_context.__exit__(None, None, None)
        main.app.dependency_overrides.clear()
    def upstream(self, request):
        path = request.url.path
        if path.endswith("/auth/account"):
            return httpx.Response(200, json={"statusCode": 200, "data": {"user": {"id": 1, "adminAreas": self.areas, "role": {"name": self.role, "active": True}}}})
        if path.endswith("/restaurants/my/access"):
            if self.access is None: return httpx.Response(400, json={"statusCode": 400, "message": "Your store was not found"})
            return httpx.Response(200, json={"statusCode": 200, "data": self.access})
        if path.endswith("/restaurants/7"):
            return httpx.Response(200, json={"statusCode": 200, "data": {"id": 7, "name": "Test", "ownerId": self.owner}})
        if path.endswith("/reviews/target-id"):
            self.assertEqual(request.url.params["targetId"], "7")
            self.assertEqual(request.url.params["size"], "50")
            return httpx.Response(200, json={"statusCode": 200, "data": {"result": self.reviews}})
        if "generateContent" in path:
            self.calls += 1
            payload = json.loads(request.content)
            self.assertEqual(payload["generationConfig"]["maxOutputTokens"], 1024)
            self.assertNotIn("Authorization", request.headers)
            self.assertIn("untrusted", payload["systemInstruction"]["parts"][0]["text"])
            return httpx.Response(200, json={"candidates": [{"content": {"parts": [{"text": json.dumps(self.analysis)}]}}]})
        raise AssertionError("Unexpected upstream request: " + str(request.url))
    def analyze(self, headers=None):
        return self.client.post("/api/v1/ai/restaurants/7/insights", headers=headers if headers is not None else {"Authorization": "Bearer synthetic"})
    def test_anonymous_is_rejected_before_provider(self):
        self.assertEqual(self.analyze({}).status_code, 401); self.assertEqual(self.calls, 0)
    def test_customer_and_wrong_owner_are_forbidden(self):
        self.role = "CUSTOMER"; self.assertEqual(self.analyze().status_code, 403)
        self.role, self.owner = "RESTAURANT", 2; self.assertEqual(self.analyze().status_code, 403); self.assertEqual(self.calls, 0)
    def test_of_the_staff_only_a_manager_of_this_store_may_analyze(self):
        self.owner = 2
        for store, rights, status in [(7, ["VIEW_ORDERS"], 403), (8, ["VIEW_INSIGHTS"], 403), (7, ["VIEW_INSIGHTS"], 200)]:
            self.access = {"restaurantId": store, "role": "MANAGER", "rights": rights}
            self.assertEqual(self.analyze().status_code, status)
    def test_an_administrator_needs_the_area_of_the_stores(self):
        self.role, self.owner = "ADMIN", 2
        for areas, status in [(None, 403), (["FINANCE"], 403), (["STORES"], 200)]:
            self.areas = areas; self.assertEqual(self.analyze().status_code, status)
    def test_authorized_result_is_structured_bounded_and_cached(self):
        first, second = self.analyze(), self.analyze()
        self.assertEqual(first.status_code, 200); self.assertEqual(second.status_code, 200)
        self.assertEqual(first.json()["scope"], "LATEST_50_ID_LINKED_REVIEWS"); self.assertEqual(self.calls, 1)
        self.assertEqual(first.json()["analysis"]["summary"], "Tốt")
    def test_shared_quota_rejects_before_paid_call(self):
        self.store.allowed = False; response = self.analyze()
        self.assertEqual(response.status_code, 429); self.assertEqual(self.calls, 0)
    def test_bad_provider_schema_is_not_returned_as_valid_analysis(self):
        self.analysis["unexpected_field"] = "bad"; response = self.analyze()
        self.assertEqual(response.status_code, 502); self.assertNotIn("unexpected_field", response.text)
    def test_empty_reviews_do_not_invoke_provider(self):
        self.reviews = []; response = self.analyze(); self.assertEqual(response.status_code, 200); self.assertEqual(self.calls, 0)
    def test_inputs_are_bounded_and_no_name_lookup_is_used(self):
        selected = main.review_input([{"id": i, "comment": "x" * 2000} for i in range(200)])
        self.assertLessEqual(len(selected), 50); self.assertLessEqual(sum(len(r["comment"]) for r in selected), 24000)
    def test_capacity_rejects_without_waiting_for_provider(self):
        with patch.object(main, "SLOTS", asyncio.Semaphore(0)):
            self.assertEqual(self.analyze().status_code, 503); self.assertEqual(self.calls, 0)
    def test_readiness_is_distinct_from_liveness(self):
        with patch.dict(os.environ, {"GEMINI_API_KEY": ""}):
            self.assertEqual(self.client.get("/api/v1/ai/health").status_code, 200)
            self.assertEqual(self.client.get("/api/v1/ai/ready").status_code, 503)
    def test_failures_do_not_expose_secrets(self):
        async def fail(*args): raise RuntimeError("secret-credential-value")
        self.store.eval = fail
        response = self.analyze(); self.assertEqual(response.status_code, 503)
        self.assertNotIn("secret-credential-value", response.text); self.assertIn("x-trace-id", response.headers)

if __name__ == "__main__": unittest.main()
