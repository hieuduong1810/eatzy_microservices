// Adds the optional extras of extras.json to the demo dishes through the public API, signed in as each owner.
// Only adds: a group or an extra that a dish already has is left alone, and nothing is ever required of the customer.
//
//   EATZY_DEMO_PASSWORD=... node add.mjs [--api http://localhost:8080] [--only owner.coma] [--check]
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
const password =
  process.env.EATZY_DEMO_PASSWORD ??
  (process.env.EATZY_DEMO_PASSWORD_FILE && readFileSync(process.env.EATZY_DEMO_PASSWORD_FILE, "utf8").trim());
if (!password) throw new Error("Set EATZY_DEMO_PASSWORD or EATZY_DEMO_PASSWORD_FILE");

const { sets, dishes: setOf } = JSON.parse(readFileSync(join(here, "extras.json"), "utf8"));
const owners = Object.keys(JSON.parse(readFileSync(join(here, "../demo-photos/photos.json"), "utf8")).restaurants);
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

async function call(method, path, token, body) {
  for (let attempt = 0; ; attempt++) {
    const response = await fetch(api + path, {
      method,
      headers: {
        Accept: "application/json",
        ...(token && { Authorization: `Bearer ${token}` }),
        ...(body && { "Content-Type": "application/json" }),
      },
      body: body && JSON.stringify(body),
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

const total = { added: 0, kept: 0, missing: 0, problems: [] };

async function doRestaurant(owner) {
  const { access_token: token } = await call("POST", "/api/v1/auth/login", undefined, {
    username: `${owner}@eatzy.test`,
    password,
  });
  const before = { ...total };
  const menu = await call("GET", "/api/v1/restaurants/my-restaurant/menu", token);
  for (const dish of menu.dishes.flatMap((category) => category.dishes)) {
    for (const wanted of sets[setOf[dish.name]] ?? []) {
      let group = dish.menuOptionGroups.find(({ name }) => name === wanted.name);
      const has = new Set((group?.menuOptions ?? []).map(({ name }) => name));
      const lacking = Object.entries(wanted.options).filter(([name]) => !has.has(name));
      total.kept += has.size;
      if (checkOnly) {
        total.missing += lacking.length;
        continue;
      }
      if (!lacking.length) continue;
      group ??= await call("POST", "/api/v1/menu-option-groups", token, {
        dish: { id: dish.id },
        groupName: wanted.name,
        minChoices: 0,
        maxChoices: wanted.max,
      });
      for (const [name, priceAdjustment] of lacking) {
        await call("POST", "/api/v1/menu-options", token, {
          menuOptionGroup: { id: group.id },
          name,
          priceAdjustment,
          isAvailable: true,
        });
        total.added++;
      }
    }
  }
  const lacks = checkOnly ? `, ${total.missing - before.missing} missing` : "";
  console.log(`${menu.name}: ${total.added - before.added} added, ${total.kept - before.kept} already there${lacks}`);
}

for (const owner of owners) {
  if (only && owner !== only) continue;
  await doRestaurant(owner).catch((error) => total.problems.push(`${owner}: ${error.message}`));
}
console.log(`Total: ${total.added} added, ${total.kept} already there, ${total.missing} missing, ${total.problems.length} problems`);
for (const problem of total.problems) console.log(` - ${problem}`);
process.exitCode = total.problems.length || total.missing ? 1 : 0;
