import asyncio
import os
import unittest
import uuid

from fastapi import HTTPException
from redis.asyncio import Redis
import main


@unittest.skipUnless(os.getenv("EATZY_AUDIT_REDIS") == "true", "requires isolated Redis fixture")
class SharedQuotaTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.first = Redis(host="127.0.0.1", port=int(os.getenv("AUDIT_REDIS_PORT", "6379")), db=2, decode_responses=True, protocol=2)
        self.second = Redis(host="127.0.0.1", port=int(os.getenv("AUDIT_REDIS_PORT", "6379")), db=2, decode_responses=True, protocol=2)
        self.prefix = uuid.uuid4().hex
        self.keys = set()

    async def asyncTearDown(self):
        if self.keys:
            await self.first.delete(*self.keys)
        await self.first.aclose()
        await self.second.aclose()

    async def attempt(self, client, user, restaurant):
        user, restaurant = self.prefix + user, self.prefix + restaurant
        self.keys.update((f"ai:quota:{{ai-quota}}:user:{user}", f"ai:quota:{{ai-quota}}:restaurant:{restaurant}"))
        try:
            await main.budget(client, user, restaurant)
            return True
        except HTTPException as error:
            self.assertEqual(error.status_code, 429)
            return False

    async def test_two_instances_share_atomic_user_limit_and_expiring_keys(self):
        result = await asyncio.gather(*(self.attempt(self.first if n % 2 else self.second, "user", "restaurant") for n in range(100)))
        self.assertEqual(sum(result), 5)
        for key in self.keys:
            self.assertGreater(await self.first.ttl(key), 0)
            self.assertLessEqual(await self.first.ttl(key), 60)

    async def test_restaurant_budget_is_shared_across_users_and_instances(self):
        result = await asyncio.gather(*(self.attempt(self.first if n % 2 else self.second, str(n), "restaurant") for n in range(100)))
        self.assertEqual(sum(result), 20)
