// Puts the pictures in photos/ on the demo restaurants through the public API, signed in as each owner.
// Only the picture addresses change; a picture that is already there and opens is left alone.
//
//   EATZY_DEMO_PASSWORD=... node upload.mjs [--api http://localhost:8080] [--only owner.gaa] [--check] [--force]
//
// The password can also come from a file: EATZY_DEMO_PASSWORD_FILE=path
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const args = process.argv.slice(2);
const option = (name) => (args.includes(name) ? args[args.indexOf(name) + 1] : undefined);
const api = (option("--api") ?? "http://localhost:8080").replace(/\/+$/, "");
const only = option("--only");
const checkOnly = args.includes("--check");
const force = args.includes("--force");
const password =
  process.env.EATZY_DEMO_PASSWORD ??
  (process.env.EATZY_DEMO_PASSWORD_FILE && readFileSync(process.env.EATZY_DEMO_PASSWORD_FILE, "utf8").trim());
if (!password) throw new Error("Set EATZY_DEMO_PASSWORD or EATZY_DEMO_PASSWORD_FILE");

const plan = JSON.parse(readFileSync(join(here, "photos.json"), "utf8"));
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
    if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${json.message ?? ""}`);
    return json.data;
  }
}

/** Opens an address and says whether a picture came back. */
async function opens(url) {
  if (!url) return false;
  const response = await fetch(url, { signal: AbortSignal.timeout(30_000) }).catch(() => undefined);
  await response?.arrayBuffer();
  return Boolean(response?.ok && response.headers.get("content-type")?.startsWith("image/"));
}

async function send(token, name, folder) {
  const bytes = readFileSync(join(here, "photos", `${name}.jpg`));
  const stored = await call("POST", "/api/v1/files", token, () => {
    const form = new FormData();
    form.append("file", new Blob([bytes], { type: "image/jpeg" }), `${name}.jpg`);
    form.append("folder", folder);
    return form;
  });
  return stored.fileName;
}

const total = { sent: 0, kept: 0, problems: [] };

async function doRestaurant(owner, { avatar, cover, dishes: own }) {
  const { access_token: token } = await call("POST", "/api/v1/auth/login", undefined, {
    username: `${owner}@eatzy.test`,
    password,
  });
  const restaurant = await call("GET", "/api/v1/restaurants/my-restaurant", token);
  const before = { ...total };
  const pictures = {};
  for (const [field, name] of [["avatarUrl", avatar], ["coverImageUrl", cover]]) {
    if (!force && (await opens(restaurant[field]))) total.kept++;
    else if (checkOnly) total.problems.push(`${restaurant.name}: ${field}`);
    else pictures[field] = await send(token, name, "restaurants");
  }
  if (Object.keys(pictures).length) {
    await call("PUT", "/api/v1/restaurants/my-restaurant", token, pictures);
    total.sent += Object.keys(pictures).length;
  }
  const menu = await call("GET", "/api/v1/restaurants/my-restaurant/menu", token);
  for (const dish of menu.dishes.flatMap((category) => category.dishes)) {
    const name = own[dish.name] ?? plan.dishes[dish.name];
    if (!force && (await opens(dish.imageUrl))) total.kept++;
    else if (!name) total.problems.push(`${restaurant.name}: no picture for "${dish.name}"`);
    else if (checkOnly) total.problems.push(`${restaurant.name}: ${dish.name}`);
    else {
      await call("PUT", "/api/v1/dishes", token, { id: dish.id, imageUrl: await send(token, name, "dishes") });
      total.sent++;
    }
  }
  console.log(`${restaurant.name}: ${total.sent - before.sent} sent, ${total.kept - before.kept} already there`);
}

for (const [owner, wanted] of Object.entries(plan.restaurants)) {
  if (only && owner !== only) continue;
  await doRestaurant(owner, wanted).catch((error) => total.problems.push(`${owner}: ${error.message}`));
}
console.log(`Total: ${total.sent} sent, ${total.kept} already there, ${total.problems.length} problems`);
for (const problem of total.problems) console.log(` - ${problem}`);
process.exitCode = total.problems.length ? 1 : 0;
