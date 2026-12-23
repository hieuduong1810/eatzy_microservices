"""Synthetic internal WALLET capture/refund/fulfillment; no real provider or owner money/data."""
import runpy
from pathlib import Path
import uuid

ROOT = Path(__file__).resolve().parents[1]
BASE = runpy.run_path(str(ROOT / "scripts/verify-isolated-saga.py"))
Smoke, check = BASE["Smoke"], BASE["check"]


class WalletSmoke(Smoke):
    def configure(self):
        super().configure()
        self.proof["scope"] = "Synthetic internal WALLET capture/refund and fulfillment with committed settlement response loss; no external provider"

    def seed(self):
        users = super().seed()
        self.sql(f"USE eatzy_payment_db; INSERT INTO wallets(user_id,balance) VALUES({users[0][0]},1000000);")
        return users

    def exercise(self, users):
        (user_id, token), (_, foreign_token) = users
        key = "synthetic-wallet-cancel-" + uuid.uuid4().hex
        request, order = self.create(user_id, token, key, "WALLET")
        order_id = int(order["id"])
        self.wait(lambda: self.workflow(order_id, token)["workflowStatus"] == "ACTIVE", "WALLET captured order")
        check(self.workflow(order_id, token)["paymentStatus"] == "PAID", "WALLET order must be paid after capture")
        _, replay = self.api("order", "/api/v1/orders", method="POST", token=token, payload=request,
                             headers={"Idempotency-Key": key}, expected=(201, 202))
        check(replay["id"] == order_id, "WALLET create replay returned another order")
        check(self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.wallet_transactions WHERE order_id={order_id};") == 2,
              "WALLET create replay captured more than once")
        self.assert_stock(99998)
        self.api("order", f"/api/v1/orders/{order_id}/customer/cancel?reason=Synthetic%20wallet%20refund",
                 method="PATCH", token=foreign_token, expected=(403,))
        for _ in range(2):
            self.api("order", f"/api/v1/orders/{order_id}/customer/cancel?reason=Synthetic%20wallet%20refund",
                     method="PATCH", token=token)
            self.wait(lambda: self.workflow(order_id, token)["workflowStatus"] == "CANCELLED", "WALLET refund compensation")
        self.assert_stock(100000)
        check(self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.wallet_transactions WHERE order_id={order_id};") == 4,
              "WALLET cancellation must have exactly capture and refund pairs")
        check(self.scalar(f"SELECT COUNT(*) FROM eatzy_payment_db.wallets WHERE user_id={user_id} AND balance=1000000;") == 1,
              "WALLET cancellation did not restore the customer's exact balance")
        check(self.scalar("SELECT COALESCE(SUM(amount),0)=0 FROM eatzy_payment_db.wallet_transactions;") == 1,
              "WALLET refund ledger must balance")
        self.record("WALLET create replay, foreign cancel rejection and refund replay", orderId=order_id, ledgerEntries=4)
        self.fulfill_order(user_id, token, foreign_token, "WALLET")
        self.wait(lambda: self.scalar("SELECT COUNT(*) FROM eatzy_order_db.order_outbox WHERE published=0;") == 0,
                  "WALLET Order outbox publication", seconds=90)
        check(self.scalar("SELECT COUNT(*) FROM eatzy_order_db.order_operations WHERE state <> 'COMPLETED';") == 0,
              "WALLET has unfinished Saga operations")
        check(BASE["http"](self.fixture_url + "/control")[1]["providerCalls"] == 0, "External provider was called")
        self.record("WALLET Saga operations complete and zero provider calls")


if __name__ == "__main__":
    WalletSmoke().execute()
