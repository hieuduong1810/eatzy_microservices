// Puts a photo behind every food type through the public API, as the admin app does. Those that have one are left alone.
//   EATZY_DEMO_PASSWORD_FILE=... node types.mjs [--api http://localhost:8080]
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const api = (args.includes("--api") ? args[args.indexOf("--api") + 1] : "http://localhost:8080").replace(/\/+$/, "");
const password = process.env.EATZY_DEMO_PASSWORD ?? readFileSync(process.env.EATZY_DEMO_PASSWORD_FILE, "utf8").trim();
const PHOTOS = {
  com: "com-suon-nuong",
  "bun-pho-hu-tieu": "pho-tai",
  "ga-ran-do-an-nhanh": "ga-sot-cay",
  "tra-sua-do-uong": "tra-sua-tran-chau-2",
  "an-vat": "xien-que",
  "lau-nuong": "lau-thai-bo",
  chay: "dau-hu-sa-ot",
  "banh-mi-do-sang": "banh-mi-cha",
};

let token;
async function call(method, path, body) {
  const isForm = body instanceof FormData;
  const response = await fetch(api + path, {
    method,
    headers: { Accept: "application/json", ...(token && { Authorization: `Bearer ${token}` }), ...(body && !isForm && { "Content-Type": "application/json" }) },
    body: isForm ? body : body && JSON.stringify(body),
    signal: AbortSignal.timeout(30_000),
  });
  const json = await response.json().catch(() => ({}));
  if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${json.message ?? ""}`);
  return json.data ?? json;
}

token = (await call("POST", "/api/v1/auth/login", { username: "admin@eatzy.test", password })).access_token;
for (const type of (await call("GET", "/api/v1/restaurant-types?page=1&size=100")).result) {
  const photo = PHOTOS[type.slug];
  if (type.image || !photo) {
    console.log(`- ${type.name}: ${type.image ? "has one" : "no photo chosen"}`);
    continue;
  }
  const form = new FormData();
  form.append("file", new Blob([readFileSync(join(here, "photos", `${photo}.jpg`))], { type: "image/jpeg" }), `${photo}.jpg`);
  form.append("folder", "restaurantType");
  const { fileName } = await call("POST", "/api/v1/files", form);
  await call("PUT", "/api/v1/restaurant-types", { ...type, image: fileName });
  console.log(`+ ${type.name}: ${photo}`);
}
