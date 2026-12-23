"""Real signed HTTP catalog ownership matrix on disposable synthetic Auth/Restaurant data.

Reuses the bounded Saga fixture without reading the owner's env, DB or running services.
Exercises catalog mutation ownership, including forbidden parent reassignment rollback.
Uses synthetic data only; this is not a load or provider test.
"""
import runpy
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BASE = runpy.run_path(str(ROOT / "scripts/verify-isolated-saga.py"))
Smoke, check = BASE["Smoke"], BASE["check"]


class CatalogSmoke(Smoke):
    def configure(self):
        super().configure()
        self.proof["scope"] = "Real Auth/JWT/current-account and catalog CRUD/approval/type and category/group/option HTTP ownership matrix; synthetic DB only"

    def start(self):
        self.created = True
        self.compose("up", "-d", "database", "redis", "zookeeper", "kafka", "fixture")
        self.wait(lambda: self.compose("exec", "-T", "database", "healthcheck.sh", "--connect", "--innodb_initialized", required=False).returncode == 0,
                  "catalog database", seconds=90)
        self.wait(lambda: self.compose("exec", "-T", "kafka", "kafka-topics", "--bootstrap-server", "kafka:9092", "--list", required=False, timeout=15).returncode == 0,
                  "catalog Kafka", seconds=120)
        for service in ("auth", "restaurant"):
            self.compose("up", "-d", BASE["service_name"](service))
            self.wait(lambda: self.healthy(service), service + " catalog readiness", seconds=180)
            print("READY " + service, flush=True)

    def seed(self):
        self.sql("USE eatzy_auth_db; INSERT INTO roles(id,name,active,version) "
                 "VALUES(1,'CUSTOMER',1,0),(2,'ADMIN',1,0),(3,'RESTAURANT',1,0),(4,'DRIVER',1,0);")
        actors = {}
        for label, role in (("owner", 3), ("foreign", 3), ("customer", 1), ("driver", 4), ("admin", 2), ("newowner", 3)):
            email = "catalog-" + label + "@example.test"
            _, user = self.api("auth", "/api/v1/auth/register", method="POST",
                               payload={"email": email, "password": self.password, "name": "Synthetic " + label}, expected=(201,))
            identifier = int(user["id"])
            self.sql(f"USE eatzy_auth_db; UPDATE users SET is_active=1,role_id={role} WHERE id={identifier};")
            _, login = self.api("auth", "/api/v1/auth/login", method="POST", payload={"username": email, "password": self.password})
            actors[label] = (identifier, login["access_token"])
        for restaurant, label in ((1, "owner"), (2, "foreign")):
            owner = actors[label][0]
            self.sql("USE eatzy_restaurant_db; "
                     f"INSERT INTO restaurants(id,owner_id,name,slug,status) VALUES({restaurant},{owner},'Synthetic {label}','catalog-{label}','OPEN'); "
                     f"INSERT INTO dish_categories(id,restaurant_id,name,slug,display_order) VALUES({restaurant},{restaurant},'Seed category','seed-{label}',1); "
                     f"INSERT INTO dishes(id,version,restaurant_id,category_id,name,price,availability_quantity) VALUES({restaurant},0,{restaurant},{restaurant},'Seed dish',10000,10); "
                     f"INSERT INTO menu_option_groups(id,dish_id,group_name,min_choices,max_choices) VALUES({restaurant},{restaurant},'Seed group',0,1); "
                     f"INSERT INTO menu_options(id,group_id,name,price_adjustment,is_available) VALUES({restaurant},{restaurant},'Seed option',0,1);")
        actors["anonymous"] = (None, None)
        return actors

    def snapshot(self):
        return self.sql("USE eatzy_restaurant_db; "
                        "SELECT id,restaurant_id,name,COALESCE(slug,''),COALESCE(display_order,-1) FROM dish_categories ORDER BY id; "
                        "SELECT id,dish_id,group_name,min_choices,max_choices FROM menu_option_groups ORDER BY id; "
                        "SELECT id,group_id,name,price_adjustment,is_available FROM menu_options ORDER BY id; "
                        "SELECT id,restaurant_id,category_id,name,price,availability_quantity FROM dishes ORDER BY id; "
                        "SELECT id,owner_id,name,status,commission_rate,average_rating,one_star_count FROM restaurants ORDER BY id; "
                        "SELECT id,name,slug,display_order FROM restaurant_types ORDER BY id;")

    def exercise(self, actors):
        cases = 0
        # These entity endpoints intentionally derive authorization from the persisted parent tree.
        definitions = (
            ("dish-categories", "restaurant", {"name": "Synthetic new category", "slug": "new-category", "displayOrder": 2}, 201),
            ("menu-option-groups", "dish", {"groupName": "Synthetic new group", "minChoices": 0, "maxChoices": 1}, 200),
            ("menu-options", "menuOptionGroup", {"name": "Synthetic new option", "priceAdjustment": 2, "isAvailable": True}, 200),
        )
        for endpoint, parent, fields, created_status in definitions:
            path = "/api/v1/" + endpoint
            create = dict(fields, **{parent: {"id": 1}})
            update = dict(create, id=1)
            for label in ("anonymous", "customer", "driver", "foreign"):
                token = actors[label][1]
                expected = 401 if label == "anonymous" else 403
                for method, suffix, payload in (("POST", "", create), ("PUT", "", update), ("DELETE", "/1", None)):
                    before = self.snapshot()
                    self.api("restaurant", path + suffix, method=method, token=token, payload=payload, expected=(expected,))
                    check(self.snapshot() == before, "Denied catalog mutation changed persisted state")
                    cases += 1
            # Category's parent is immutable/ignored by its update contract; groups/options can move.
            # Neither contract may move data into another owner's tree.
            before = self.snapshot()
            self.api("restaurant", path, method="PUT", token=actors["owner"][1],
                     payload=({"id": 1, parent: {"id": 2}} if endpoint == "dish-categories"
                              else dict(update, **{parent: {"id": 2}})),
                     expected=(200,) if endpoint == "dish-categories" else (403,))
            check(self.snapshot() == before, "Denied parent reassignment did not roll back all changes")
            cases += 1
            self.api("restaurant", path, method="POST", token=actors["owner"][1],
                     payload=dict(fields, **{parent: {"id": 2}}), expected=(403,))
            check(self.snapshot() == before, "Owner created a child inside a foreign parent")
            cases += 1
            for label, parent_id in (("owner", 1), ("admin", 2)):
                # Distinct slugs/names avoid confusing a uniqueness error with authorization.
                body = dict(fields, **{parent: {"id": parent_id}})
                if endpoint == "dish-categories":
                    body.update(name="Created " + label, slug="created-" + label)
                _, created = self.api("restaurant", path, method="POST", token=actors[label][1], payload=body, expected=(created_status,))
                identifier = int(created["id"])
                self.api("restaurant", path, method="PUT", token=actors[label][1], payload=dict(body, id=identifier))
                self.api("restaurant", path + "/" + str(identifier), method="DELETE", token=actors[label][1])
                cases += 3
            self.record(endpoint + " signed HTTP ownership and parent rollback matrix", cases=20)
        check(cases == 60, "Incomplete catalog matrix")
        self.record("real Auth/JWT category/group/option matrix complete; all denied writes leave DB unchanged", cases=cases)
        self.exercise_extended(actors)

    def exercise_extended(self, actors):
        cases = 0

        def call(label, method, path, payload=None, expected=(200,), unchanged=False):
            nonlocal cases
            before = self.snapshot() if unchanged else None
            result = self.api("restaurant", "/api/v1/" + path, method=method,
                              token=actors[label][1], payload=payload, expected=expected)
            if unchanged:
                check(self.snapshot() == before, "Denied/ignored extended catalog command changed persisted state")
            cases += 1
            return result[1]

        # Types are shared administration, including edits to existing IDs.
        type_body = {"name": "Synthetic type", "slug": "extended-type", "displayOrder": 1}
        created_type = call("admin", "POST", "restaurant-types", type_body)
        type_id = int(created_type["id"])
        for label in ("anonymous", "customer", "driver", "owner", "foreign"):
            denied = (401,) if label == "anonymous" else (403,)
            for method, path, body in (("POST", "restaurant-types", dict(type_body, slug="denied-type")),
                                       ("PUT", "restaurant-types", dict(type_body, id=type_id)),
                                       ("DELETE", "restaurant-types/" + str(type_id), None)):
                call(label, method, path, body, denied, unchanged=True)
        call("admin", "PUT", "restaurant-types", {"id": type_id, "name": "Updated type"})
        call("admin", "DELETE", "restaurant-types/" + str(type_id))

        # Owners cannot change other restaurants or approve their own application.
        for label in ("anonymous", "customer", "driver", "foreign"):
            denied = (401,) if label == "anonymous" else (403,)
            call(label, "PUT", "restaurants", {"id": 1, "name": "Forbidden rename"}, denied, unchanged=True)
            call(label, "DELETE", "restaurants/1", expected=denied, unchanged=True)
        for label in ("anonymous", "customer", "driver", "owner", "foreign"):
            call(label, "POST", "restaurants/1/approve",
                 expected=(401,) if label == "anonymous" else (403,), unchanged=True)
        call("owner", "PUT", "restaurants", {"id": 1, "name": "Must roll back", "status": "APPROVED"},
             (403,), unchanged=True)
        # These fields are deliberately ignored by the owner's partial update contract.
        call("owner", "PUT", "restaurants", {"id": 1, "ownerId": actors["foreign"][0],
             "commissionRate": 99, "averageRating": 5, "oneStarCount": 999}, unchanged=True)
        approved = call("admin", "POST", "restaurants/1/approve")
        check(approved["status"] == "APPROVED", "Admin approval did not persist its status")

        restaurant_body = {"name": "Synthetic onboarding", "slug": "extended-onboarding", "status": "APPROVED",
                           "ownerId": actors["foreign"][0], "commissionRate": 99, "averageRating": 5, "oneStarCount": 999}
        for label in ("anonymous", "customer", "driver"):
            call(label, "POST", "restaurants", restaurant_body,
                 (401,) if label == "anonymous" else (403,), unchanged=True)
        created = call("newowner", "POST", "restaurants", restaurant_body, (201,))
        check(int(created["ownerId"]) == actors["newowner"][0] and created["status"] == "PENDING",
              "Owner injection escaped restaurant onboarding")
        check(created.get("commissionRate") is None and float(created["averageRating"]) == 0,
              "Owner injected approval/financial/rating fields")
        call("newowner", "PUT", "restaurants", {"id": int(created["id"]), "name": "Updated onboarding"})
        call("newowner", "DELETE", "restaurants/" + str(created["id"]))
        admin_restaurant = call("admin", "POST", "restaurants", {"name": "Synthetic admin restaurant",
                "slug": "extended-admin", "ownerId": actors["admin"][0], "status": "OPEN"}, (201,))

        dish_body = {"name": "Synthetic HTTP dish", "category": {"id": 1}, "price": 10000, "availabilityQuantity": 2}
        for label in ("anonymous", "customer", "driver", "foreign"):
            call(label, "POST", "dishes", dish_body, (401,) if label == "anonymous" else (400, 403), unchanged=True)
            call(label, "PUT", "dishes", {"id": 1, "name": "Forbidden dish"},
                 (401,) if label == "anonymous" else (400, 403), unchanged=True)
            call(label, "DELETE", "dishes/1", expected=(401,) if label == "anonymous" else (403,), unchanged=True)
        call("owner", "POST", "dishes", dict(dish_body, category={"id": 2}), (400,), unchanged=True)
        call("admin", "PUT", "dishes", {"id": 1, "name": "Admin changed existing dish"})
        call("admin", "PUT", "dishes", {"id": 1, "category": {"id": 2}}, (400,), unchanged=True)
        for label in ("owner", "admin"):
            body = dict(dish_body, name="Created dish " + label)
            if label == "admin": body.pop("category")
            dish = call(label, "POST", "dishes", body, (201,))
            call(label, "PUT", "dishes", {"id": int(dish["id"]), "price": 15000})
            call(label, "DELETE", "dishes/" + str(dish["id"]))
        call("admin", "DELETE", "restaurants/" + str(admin_restaurant["id"]))
        self.record("extended real signed HTTP restaurant/approval/type/dish matrix; denied state unchanged", cases=cases)


if __name__ == "__main__":
    CatalogSmoke().execute()
