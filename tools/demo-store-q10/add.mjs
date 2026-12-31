// Adds one test store in District 10 with its owner account, menu and pictures, through the public API.
// Safe to run again (for example after the demo data was replaced): what is already there is left alone.
//
//   EATZY_DEMO_PASSWORD=... node add.mjs [--api http://localhost:8080]
//
// The password can also come from a file: EATZY_DEMO_PASSWORD_FILE=path. The new owner gets the same password.
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const photos = join(dirname(fileURLToPath(import.meta.url)), "../demo-photos/photos");
const args = process.argv.slice(2);
const api = (args.includes("--api") ? args[args.indexOf("--api") + 1] : "http://localhost:8080").replace(/\/+$/, "");
const password =
  process.env.EATZY_DEMO_PASSWORD ??
  (process.env.EATZY_DEMO_PASSWORD_FILE && readFileSync(process.env.EATZY_DEMO_PASSWORD_FILE, "utf8").trim());
if (!password) throw new Error("Set EATZY_DEMO_PASSWORD or EATZY_DEMO_PASSWORD_FILE");

const owner = { email: "owner.q10@eatzy.test", name: "Chủ quán Cơm Tấm Quận 10", phoneNumber: "0909100010" };
const store = {
  name: "Cơm Tấm Sư Vạn Hạnh",
  slug: "com-tam-su-van-hanh",
  address: "Sư Vạn Hạnh, Phường 12, Quận 10, TP. Hồ Chí Minh",
  description: "Cơm tấm và trà sữa tại Quận 10",
  latitude: 10.7712,
  longitude: 106.6696,
  contactPhone: "02838100010",
  schedule: "00:00-23:59 hằng ngày",
  status: "OPEN",
  commissionRate: 15,
};
const pictures = { avatarUrl: "ava-com-2", coverImageUrl: "bia-com-1" };
const more = { name: "Món thêm", max: 3, options: { "Cơm thêm": 5000, "Chả trứng": 10000, "Bì heo": 8000 } };
const menu = {
  Cơm: [
    ["Cơm sườn nướng", 42000, 15100, 6, "com_suon", "MEDIUM", "com-suon-nuong", more],
    ["Cơm sườn bì chả", 52000, 19500, 7, "com_suon", "MEDIUM", "com-suon-bi-cha", more],
    ["Cơm gà xối mỡ", 45000, 15100, 6, "com_ga", "MEDIUM", "com-ga-xoi-mo", more],
    ["Cơm trứng chiên", 32000, 9300, 4, "com_chay", "LOW", "com-trung-chien"],
  ],
  "Món thêm": [
    ["Canh chua", 20000, 6500, 3, "canh", "MEDIUM", "canh-chua"],
    ["Bánh flan", 15000, 6100, 1, "phu", "HIGH", "banh-flan"],
  ],
  "Đồ uống": [
    ["Trà sữa trân châu", 38000, 11200, 4, "tra_sua", "MEDIUM", "tra-sua-tran-chau"],
    ["Trà đào cam sả", 42000, 12100, 4, "tra_trai_cay", "MEDIUM", "tra-dao-cam-sa"],
  ],
};

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
async function call(method, path, token, body) {
  for (let attempt = 0; ; attempt++) {
    const form = typeof body === "function" ? body() : undefined;
    const response = await fetch(api + path, {
      method,
      headers: {
        Accept: "application/json",
        ...(token && { Authorization: `Bearer ${token}` }),
        ...(body && !form && { "Content-Type": "application/json" }),
      },
      body: form ?? (body && JSON.stringify(body)),
      signal: AbortSignal.timeout(30_000),
    });
    if (response.status === 429 && attempt < 5) {
      await wait((Number(response.headers.get("retry-after")) || 5) * 1000);
      continue;
    }
    const json = await response.json().catch(() => ({}));
    if (!response.ok) throw Object.assign(new Error(`${method} ${path}: ${response.status} ${json.message ?? ""}`), { status: response.status });
    return json.data;
  }
}
const signIn = (username) => call("POST", "/api/v1/auth/login", undefined, { username, password }).then((r) => r.access_token);
async function send(token, name, folder) {
  const bytes = readFileSync(join(photos, `${name}.jpg`));
  const stored = await call("POST", "/api/v1/files", token, () => {
    const form = new FormData();
    form.append("file", new Blob([bytes], { type: "image/jpeg" }), `${name}.jpg`);
    form.append("folder", folder);
    return form;
  });
  return stored.fileName;
}

let token = await signIn(owner.email).catch(() => undefined);
let mine = token && (await call("GET", "/api/v1/restaurants/my-restaurant", token).catch(() => undefined));
if (!mine) {
  const admin = await signIn("admin@eatzy.test");
  let account = await call("GET", `/api/v1/users/email/${owner.email}`, admin).catch(() => undefined);
  account ??= await call("POST", "/api/v1/auth/register", undefined, { ...owner, password });
  const role = (await call("GET", "/api/v1/roles?size=20", admin)).result.find(({ name }) => name === "RESTAURANT");
  await call("PUT", "/api/v1/users", admin, { ...owner, id: account.id, role: { id: role.id } });
  await call("PUT", `/api/v1/users/${account.id}/active?isActive=true`, admin);
  const type = (await call("GET", "/api/v1/restaurant-types?size=50", admin)).result.find(({ name }) => name === "Cơm");
  await call("POST", "/api/v1/restaurants", admin, {
    ...store,
    ownerId: account.id,
    restaurantTypes: type && [{ id: type.id }],
  });
  token = await signIn(owner.email);
  mine = await call("GET", "/api/v1/restaurants/my-restaurant", token);
  console.log("Store created");
}

const lacking = Object.entries(pictures).filter(([field]) => !mine[field]);
if (lacking.length) {
  const body = {};
  for (const [field, name] of lacking) body[field] = await send(token, name, "restaurants");
  await call("PUT", "/api/v1/restaurants/my-restaurant", token, body);
}
await call("PUT", "/api/v1/restaurants/my/opening-hours", token,
  [1, 2, 3, 4, 5, 6, 7].map((dayOfWeek) => ({ dayOfWeek, openTime: "00:00", closeTime: "23:59", seq: 0 })));
await call("GET", "/api/v1/wallets/my-wallet", token);

const now = (await call("GET", "/api/v1/restaurants/my-restaurant/menu", token)).dishes;
let order = 0;
for (const [category, dishes] of Object.entries(menu)) {
  order++;
  const there = now.find(({ name }) => name === category);
  const { id: categoryId } =
    there ??
    (await call("POST", "/api/v1/dish-categories", token, {
      name: category, slug: `q10-${order}`, displayOrder: order, restaurant: { id: mine.id },
    }));
  for (const [name, price, costPrice, prepTimeMinutes, dishType, perishability, picture, extras] of dishes) {
    if (there?.dishes?.some((dish) => dish.name === name)) continue;
    const dish = await call("POST", "/api/v1/dishes", token, {
      name, price, costPrice, prepTimeMinutes, dishType, perishability,
      description: `${name} - ${store.name}`,
      salvageRate: 0, batchSize: 1, availabilityQuantity: 200, active: true,
      imageUrl: await send(token, picture, "dishes"),
      restaurant: { id: mine.id }, category: { id: categoryId },
    });
    if (extras) {
      const group = await call("POST", "/api/v1/menu-option-groups", token, {
        dish: { id: dish.id }, groupName: extras.name, minChoices: 0, maxChoices: extras.max,
      });
      for (const [option, priceAdjustment] of Object.entries(extras.options))
        await call("POST", "/api/v1/menu-options", token, {
          menuOptionGroup: { id: group.id }, name: option, priceAdjustment, isAvailable: true,
        });
    }
    console.log(`+ ${name}`);
  }
}
const last = (await call("GET", "/api/v1/restaurants/my-restaurant/menu", token)).dishes;
console.log(`${mine.name} (${mine.id}), ${mine.status}: ${last.flatMap(({ dishes }) => dishes).length} dishes; owner ${owner.email}`);
