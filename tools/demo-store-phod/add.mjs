// Gives the pho store more ingredients, dishes and staff, each in another state, through the public API and in the order
// the owner would do it: supplier, ingredient, delivery, dish with photo, recipe, cost. That way the menu, the stock, the
// reports and the Advisor all count with the same numbers. No sales are made up: new dishes start without any.
// Safe to run again: what is already there by name is left alone.
//
//   EATZY_DEMO_PASSWORD_FILE=... EATZY_STAFF_PASSWORD=... node add.mjs [--api http://localhost:8080]
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const photos = join(dirname(fileURLToPath(import.meta.url)), "../demo-photos/photos");
const args = process.argv.slice(2);
const api = (args.includes("--api") ? args[args.indexOf("--api") + 1] : "http://localhost:8080").replace(/\/+$/, "");
const password =
  process.env.EATZY_DEMO_PASSWORD ??
  (process.env.EATZY_DEMO_PASSWORD_FILE && readFileSync(process.env.EATZY_DEMO_PASSWORD_FILE, "utf8").trim());
const staffPassword = process.env.EATZY_STAFF_PASSWORD;
if (!password || !staffPassword) throw new Error("Set EATZY_DEMO_PASSWORD(_FILE) and EATZY_STAFF_PASSWORD (8 characters or more)");

const SUPPLIERS = [
  { name: "Thực phẩm đông lạnh Sài Gòn", phone: "0900000000", leadTimeDays: 1, orderCutoffTime: "16:00" },
  { name: "Đại lý nước giải khát Phương Nam", phone: "0900000000", leadTimeDays: 2, orderCutoffTime: "17:00" },
];
const [FROZEN, DRINKS] = SUPPLIERS.map(({ name }) => name);
const [MARKET, SPICES, PACKAGING] = ["Chợ đầu mối Thủ Đức", "Công ty gia vị Hương Việt", "Bao bì Xanh"];
// name, unit, cost of one unit, days it keeps, pack, least order, supplier, came in, thrown away with the reason
// prettier-ignore
const INGREDIENTS = [
  ["Bò viên đông lạnh", "cái", 2000, 60, 100, 100, FROZEN, 300],
  ["Nạm bò đông lạnh", "g", 170, 60, 1000, 2000, FROZEN, 1500], // runs low
  ["Sụn bò đông lạnh", "g", 150, 60, 1000, 2000, FROZEN, 2000, "Tủ đông hỏng, phải bỏ cả lô"], // out
  ["Trứng gà", "cái", 3000, 20, 30, 30, MARKET, 60],
  ["Nước ngọt lon", "cái", 7000, 180, 24, 48, DRINKS, 72],
  ["Trà khô", "g", 180, 180, 500, 500, SPICES, 1000],
  ["Đường cát", "g", 22, 180, 1000, 2000, SPICES, 5000],
  ["Tắc tươi", "g", 30, 7, 1000, 1000, MARKET, 1500],
  ["Ly nhựa có nắp", "cái", 700, 365, 50, 100, PACKAGING, 100],
  ["Hộp giấy mang đi", "cái", 1300, 365, 100, 200, PACKAGING, 40], // in no recipe, less than one pack
];
const BROTH = { "Xương bò": 250, "Bún tươi": 180, "Rau sống": 30 };
const PHO = { dishType: "pho", perishability: "HIGH", salvageRate: 0, prepTimeMinutes: 6 };
const DRINK = { dishType: "drink", perishability: "LOW", salvageRate: 0.5, prepTimeMinutes: 2 };
const WASTE = 0.03;
// category, name, price, left for sale today, photo, description, recipe, what the kitchen knows about it
// prettier-ignore
const DISHES = [
  ["Phở", "Phở bò viên", 55000, 25, "pho-dac-biet-2", "Bò viên dai, nước dùng xương hầm", { "Bò viên đông lạnh": 5, ...BROTH }, PHO],
  ["Phở", "Phở nạm", 65000, 20, "ava-pho", "Nạm bò thái lát, hành tây ngâm", { "Nạm bò đông lạnh": 110, ...BROTH }, PHO],
  ["Phở", "Phở sụn", 70000, 15, "bia-pho", "Sụn bò hầm mềm", { "Sụn bò đông lạnh": 120, ...BROTH }, PHO],
  ["Món thêm", "Xiên bò viên chiên", 20000, 30, "bo-vien-chien", "4 viên một xiên, kèm tương", { "Bò viên đông lạnh": 4 }, { dishType: "them", perishability: "LOW", salvageRate: 0.2, prepTimeMinutes: 4 }],
  ["Món thêm", "Trứng ốp la thêm", 9000, 0, "trung-op-la", "Một trứng, lòng đào", { "Trứng gà": 1 }, { dishType: "them", perishability: "LOW", salvageRate: 0.2, prepTimeMinutes: 3 }],
  ["Đồ uống", "Nước ngọt lon", 15000, 60, "nuoc-ngot-lon", "Lon 330 ml, ướp lạnh", { "Nước ngọt lon": 1 }, DRINK],
  ["Đồ uống", "Trà tắc", 18000, 3, "tra-tac", "Trà pha mỗi sáng, tắc tươi", { "Trà khô": 5, "Đường cát": 25, "Tắc tươi": 30, "Ly nhựa có nắp": 1 }, { ...DRINK, perishability: "MEDIUM", salvageRate: 0.1 }],
];
const STAFF = [
  { name: "Nguyễn Minh Anh", email: "quanly.phod@eatzy.test", phoneNumber: "0909200501", role: "MANAGER" },
  { name: "Trần Gia Bảo", email: "thungan.phod@eatzy.test", phoneNumber: "0909200502", role: "CASHIER" },
  { name: "Lê Hoài Nam", email: "bep.phod@eatzy.test", phoneNumber: "0909200503", role: "KITCHEN" },
  { name: "Phạm Ngọc Hà", email: "nghiviec.phod@eatzy.test", phoneNumber: "0909200504", role: "CASHIER", isLocked: true },
];

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
let token;
async function call(method, path, body) {
  for (let attempt = 0; ; attempt++) {
    const form = typeof body === "function" ? body() : undefined;
    const response = await fetch(api + path, {
      method,
      headers: { Accept: "application/json", ...(token && { Authorization: `Bearer ${token}` }), ...(body && !form && { "Content-Type": "application/json" }) },
      body: form ?? (body && JSON.stringify(body)),
      signal: AbortSignal.timeout(30_000),
    });
    if (response.status === 429 && attempt < 5) {
      await wait((Number(response.headers.get("retry-after")) || 5) * 1000);
      continue;
    }
    const json = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${json.message ?? ""}`);
    return json.data ?? json;
  }
}
async function sendPhoto(name) {
  const bytes = readFileSync(join(photos, `${name}.jpg`));
  const stored = await call("POST", "/api/v1/files", () => {
    const form = new FormData();
    form.append("file", new Blob([bytes], { type: "image/jpeg" }), `${name}.jpg`);
    form.append("folder", "dishes");
    return form;
  });
  return stored.fileName;
}
const byName = (rows) => new Map(rows.map((row) => [row.name, row]));
const OPS = "/api/v1/restaurants/my";

token = (await call("POST", "/api/v1/auth/login", { username: "owner.phod@eatzy.test", password })).access_token;
const { restaurantId } = await call("GET", `${OPS}/access`);

const suppliers = byName(await call("GET", `${OPS}/inventory/suppliers`));
for (const supplier of SUPPLIERS)
  if (!suppliers.has(supplier.name)) suppliers.set(supplier.name, await call("POST", `${OPS}/inventory/suppliers`, supplier));

const ingredients = byName(await call("GET", `${OPS}/inventory/ingredients`));
for (const [name, unit, unitCost, shelfLifeDays, packSize, minOrderQty, supplier, qty, ruined] of INGREDIENTS) {
  if (ingredients.has(name)) continue;
  const supplierId = suppliers.get(supplier)?.id;
  if (!supplierId) throw new Error(`Supplier missing: ${supplier}`);
  const saved = await call("POST", `${OPS}/inventory/ingredients`, { name, unit, unitCost, shelfLifeDays, packSize, minOrderQty, supplierId, safetyDays: 2, active: true });
  ingredients.set(name, saved);
  await call("POST", `${OPS}/inventory/receipts`, { ingredientId: saved.id, qty, unitCost, note: "Nhập lần đầu" });
  if (ruined) await call("POST", `${OPS}/inventory/waste`, { ingredientId: saved.id, qty, note: ruined });
  console.log(`+ ingredient ${name}`);
}

const categories = byName(await call("GET", `/api/v1/dish-categories/restaurant/${restaurantId}`));
const dishes = byName(await call("GET", `${OPS}/dish-ops`));
for (const [category, name, price, availabilityQuantity, photo, description, recipe, kitchen] of DISHES) {
  if (dishes.has(name)) continue;
  if (!categories.has(category))
    categories.set(category, await call("POST", "/api/v1/dish-categories", { name: category, displayOrder: categories.size + 1, restaurant: { id: restaurantId } }));
  // Closed for sale until its recipe is there, or it could be ordered without using up anything
  const dish = await call("POST", "/api/v1/dishes", {
    category: { id: categories.get(category).id }, name, description, price, imageUrl: await sendPhoto(photo), availabilityQuantity: 0, menuOptionGroups: [],
  });
  const lines = Object.entries(recipe).map(([ingredient, qtyPerPortion]) => {
    const { id, unitCost } = ingredients.get(ingredient) ?? {};
    if (!id) throw new Error(`${name}: ingredient missing: ${ingredient}`);
    // Counted things do not get lost on the way to the plate
    return { ingredientId: id, qtyPerPortion, wastePct: ingredients.get(ingredient).unit === "cái" ? 0 : WASTE, unitCost };
  });
  await call("PUT", `${OPS}/inventory/bom/${dish.id}`, lines.map(({ unitCost, ...line }) => line));
  const costPrice = Math.round(lines.reduce((sum, { qtyPerPortion, wastePct, unitCost }) => sum + qtyPerPortion * (1 + wastePct) * unitCost, 0));
  await call("PUT", `${OPS}/dish-ops/${dish.id}`, { costPrice, batchSize: 1, ...kitchen });
  await call("PUT", `/api/v1/dishes/${dish.id}/availability`, { quantity: availabilityQuantity });
  console.log(`+ dish ${name}, costs ${costPrice}`);
}

const staff = new Set((await call("GET", `${OPS}/staff`)).map(({ email }) => email));
for (const { isLocked, ...person } of STAFF) {
  if (staff.has(person.email)) continue;
  const member = await call("POST", `${OPS}/staff`, { ...person, password: staffPassword });
  if (isLocked) await call("PUT", `${OPS}/staff/${member.id}`, { isActive: false });
  console.log(`+ staff ${person.email} ${person.role}${isLocked ? ", locked" : ""}`);
}
console.log("Done");
