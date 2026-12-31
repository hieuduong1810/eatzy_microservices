// Fills a few demo accounts with every order status, carts, favourites and addresses. Everything goes through the
// public API as the apps do it: the customer pays, the store accepts, the server finds the driver, the driver accepts.
// Safe to run again: an order that is already on its way is taken further, never made twice.
//
//   EATZY_DEMO_PASSWORD_FILE=... node fill.mjs [--api http://localhost:8080] [--timed] [--only khach0007]
//
// --timed makes only the orders that the server cancels by itself when the store does not answer
// (setting RESTAURANT_RESPONSE_TIMEOUT_MINUTES).
// Every account is signed in here, so phones that use one of them have to sign in again.
import { randomUUID } from "node:crypto";
import { readFileSync } from "node:fs";

const args = process.argv.slice(2);
const api = (args.includes("--api") ? args[args.indexOf("--api") + 1] : "http://localhost:8080").replace(/\/+$/, "");
const password =
  process.env.EATZY_DEMO_PASSWORD ??
  (process.env.EATZY_DEMO_PASSWORD_FILE && readFileSync(process.env.EATZY_DEMO_PASSWORD_FILE, "utf8").trim());
if (!password) throw new Error("Set EATZY_DEMO_PASSWORD or EATZY_DEMO_PASSWORD_FILE");

const STEPS = ["PENDING", "PREPARING", "DRIVER_ASSIGNED", "READY", "PICKED_UP", "ARRIVED"];
/** customer, store, dishes by name, driver, how far it goes */
const LASTING = [
  ["khach0002", "phod", { "Phở đặc biệt": 1, Quẩy: 2 }, "driver006", "DRIVER_ASSIGNED"],
  ["khach0002", "gaa", 2, "driver007", "READY"],
  ["khach0002", "ane", 3, "driver008", "PICKED_UP"],
  ["khach0002", "bunc", 1, "driver009", "ARRIVED"],
  ["khach0003", "phod", { "Phở bò tái": 2 }, "driver010", "DRIVER_ASSIGNED"],
  ["khach0004", "phod", { "Phở bò chín": 1, Quẩy: 1 }, "driver011", "READY"],
  ["khach0005", "phod", { "Phở đặc biệt": 1 }, "driver012", "READY"],
  ["khach0006", "phod", { "Phở bò tái": 1, "Phở bò chín": 1 }, "driver013", "PICKED_UP"],
];
const TIMED = [
  // The driver only waits nearby and goes offline again: with nobody free the delivery fee doubles.
  // No more than two: more waiting orders than free drivers raise the fee of everybody.
  ["khach0002", "bmk", 2, "driver014", "PENDING"],
  ["khach0007", "phod", { "Phở bò tái": 1, Quẩy: 1 }, "driver014", "PENDING"],
];
const STAR = "khach0002";
const STORES = { coma: 1, comb: 2, comg: 3, bunc: 4, phod: 5, gaa: 6, pizzae: 7, trad: 8, trae: 9, traf: 10, ane: 11, anh: 12, lauf: 13, chayh: 14, bmk: 15 };
/** They stay closed, to show a favourite and a cart whose store is closed. */
const CLOSED = ["anh", "lauf"];
const FAVOURITES = ["phod", "trad", "ane", "chayh", "anh", "lauf"];
/** store: number of different dishes */
const CARTS = { trad: 1, pizzae: 2, anh: 1, lauf: 2 };
const ADDRESSES = [
  { label: "Work", addressLine: "Khu Công nghệ cao, Tân Phú, TP. Thủ Đức", latitude: 10.8565, longitude: 106.7859 },
  { label: "University", addressLine: "Trường ĐH Công nghệ Thông tin, Linh Trung, TP. Thủ Đức", latitude: 10.87, longitude: 106.8031 },
  { label: "Parents' home", addressLine: "Sư Vạn Hạnh, Phường 12, Quận 10, TP. Hồ Chí Minh", latitude: 10.772, longitude: 106.67 },
];

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
async function call(method, path, token, body, headers) {
  for (let attempt = 0; ; attempt++) {
    const response = await fetch(api + path, {
      method,
      headers: { Accept: "application/json", "Content-Type": "application/json", ...(token && { Authorization: `Bearer ${token}` }), ...headers },
      body: body && JSON.stringify(body),
      signal: AbortSignal.timeout(45_000),
    });
    if (response.status === 429 && attempt < 6) {
      await wait((Number(response.headers.get("retry-after")) || 5) * 1000);
      continue;
    }
    const json = await response.json().catch(() => ({}));
    if (!response.ok) throw new Error(`${method} ${path}: ${response.status} ${json.message ?? ""}`);
    return json.data ?? json;
  }
}
const sessions = new Map();
function signIn(name) {
  if (!sessions.has(name))
    sessions.set(
      name,
      call("POST", "/api/v1/auth/login", null, { username: `${name}@eatzy.test`, password }).then((r) => ({ token: r.access_token, id: r.user.id })),
    );
  return sessions.get(name);
}
async function until(what, check, seconds = 60) {
  for (const end = Date.now() + seconds * 1000; Date.now() < end; await wait(1500)) {
    const found = await check();
    if (found) return found;
  }
  throw new Error(`Waited too long: ${what}`);
}

/** Sends the position as the driver app does, until it is closed. */
async function onDuty(name, { latitude, longitude }) {
  const { token } = await signIn(name);
  const { status } = await call("GET", "/api/v1/driver-profiles/my-profile/status", token);
  if (status === "OFFLINE") await call("POST", "/api/v1/driver-profiles/go-online", token);
  const socket = new WebSocket(`${api.replace(/^http/, "ws")}/ws/websocket`);
  const send = (command, headers, body = "") =>
    socket.send(`${command}\n${Object.entries(headers).map(([k, v]) => `${k}:${v}`).join("\n")}\n\n${body}\0`);
  let timer;
  await new Promise((resolve, reject) => {
    socket.onopen = () => send("CONNECT", { "accept-version": "1.2", host: "eatzy", "heart-beat": "0,0", Authorization: `Bearer ${token}` });
    socket.onerror = () => reject(new Error(`${name}: no connection for the position`));
    socket.onmessage = ({ data }) => {
      if (String(data).startsWith("ERROR")) reject(new Error(`${name}: ${String(data).slice(0, 200)}`));
      if (!String(data).startsWith("CONNECTED")) return;
      const report = () => send("SEND", { destination: "/app/driver/location", "content-type": "application/json" }, JSON.stringify({ latitude, longitude }));
      report();
      timer = setInterval(report, 4000);
      resolve();
    };
  });
  return () => { clearInterval(timer); socket.close(); };
}

const menus = new Map();
async function dishesOf(store) {
  if (!menus.has(store)) menus.set(store, call("GET", `/api/v1/restaurants/${STORES[store]}/menu`));
  return (await menus.get(store)).dishes.flatMap(({ dishes }) => dishes).filter(({ availabilityQuantity }) => availabilityQuantity > 2);
}
/** `wanted`: how many different dishes, or the names with their numbers. */
async function pick(store, wanted) {
  const all = await dishesOf(store);
  const chosen = typeof wanted === "number"
    ? all.slice(0, wanted).map((dish, i) => [dish, i === 0 ? 1 : i])
    : Object.entries(wanted).map(([name, quantity]) => [all.find((dish) => dish.name === name), quantity]);
  if (chosen.length === 0 || chosen.some(([dish]) => !dish)) throw new Error(`${store}: a dish is missing or sold out`);
  // Only what has to be chosen, and one more thing where the first dish offers it
  return chosen.map(([dish, quantity], row) => ({
    dish: { id: dish.id },
    quantity,
    options: (dish.menuOptionGroups ?? []).flatMap(({ minChoices, menuOptions }) => (menuOptions ?? []).slice(0, Math.max(minChoices ?? 0, row === 0 ? 1 : 0))),
  }));
}

const isBusy = (order) => /_PENDING$/.test(order.workflowStatus ?? "");
const ACTIVE = STEPS.map((status) => `orderStatus~'${status}'`).join(" or ");
async function run([customer, store, wanted, driver, goal]) {
  const say = (text) => console.log(`${customer} → ${store}: ${text}`);
  const buyer = await signIn(customer);
  const place = await call("GET", `/api/v1/restaurants/${STORES[store]}`);
  const mine = async () =>
    (await call("GET", `/api/v1/orders/my-customer?page=1&size=50&filter=${encodeURIComponent(ACTIVE)}`, buyer.token)).result.filter(
      (order) => order.restaurant.id === STORES[store],
    );
  let [order] = await mine();
  const read = async () => (order = await call("GET", `/api/v1/orders/${order.id}`, buyer.token));
  const settled = () => until(`order ${order.id}`, async () => (isBusy(await read()) ? null : order));
  const reached = (status) => STEPS.indexOf(order?.orderStatus) >= STEPS.indexOf(status);
  if (order && reached(goal)) return say(`#${order.id} already ${order.orderStatus}`);

  const stop = driver && !(order && reached("DRIVER_ASSIGNED")) ? await onDuty(driver, place) : null;
  try {
    if (!order) {
      const [home] = await call("GET", "/api/v1/addresses/me", buyer.token);
      const to = { deliveryLatitude: home.latitude, deliveryLongitude: home.longitude };
      const { deliveryFee } = await call("POST", "/api/v1/orders/delivery-fee", buyer.token, { restaurantId: STORES[store], ...to });
      const items = await pick(store, wanted);
      order = await call(
        "POST",
        "/api/v1/orders",
        buyer.token,
        {
          customer: { id: buyer.id },
          restaurant: { id: STORES[store] },
          deliveryAddress: home.address_line,
          ...to,
          deliveryFee,
          paymentMethod: "WALLET",
          vouchers: [],
          orderItems: items.map(({ dish, quantity, options }) => ({ dish, quantity, orderItemOptions: options.map(({ id }) => ({ menuOption: { id } })) })),
        },
        { "Idempotency-Key": randomUUID() },
      );
      await settled();
      if (order.paymentStatus !== "PAID") throw new Error(`#${order.id} is ${order.paymentStatus}`);
      say(`#${order.id} placed, ${order.totalAmount} from the wallet`);
    }
    if (goal === "PENDING") return;
    const owner = await signIn(`owner.${store}`);
    if (order.orderStatus === "PENDING") await call("PATCH", `/api/v1/orders/${order.id}/restaurant/accept`, owner.token);
    const rider = await signIn(driver);
    if (!reached("DRIVER_ASSIGNED") || order.assignedAt) {
      await until(`a driver for #${order.id}`, async () => ((await read()).driver && !isBusy(order) ? order : null), 90);
      if (order.driver.id !== rider.id) throw new Error(`#${order.id} went to ${order.driver.email}: another driver is online`);
      if (order.assignedAt) await call("PATCH", `/api/v1/orders/${order.id}/driver/accept`, rider.token);
      await until(`the driver of #${order.id}`, async () => (!isBusy(await read()) && !order.assignedAt ? order : null));
    }
    for (const [status, path, who] of [
      ["READY", "restaurant/ready", owner],
      ["PICKED_UP", "driver/picked-up", rider],
      ["ARRIVED", "driver/arrived", rider],
    ]) {
      if (STEPS.indexOf(status) > STEPS.indexOf(goal) || STEPS.indexOf(order.orderStatus) >= STEPS.indexOf(status)) continue;
      await call("PATCH", `/api/v1/orders/${order.id}/${path}`, who.token);
      await read();
    }
    say(`#${order.id} ${order.orderStatus}, ${driver}`);
  } finally {
    stop?.();
    if (stop && goal === "PENDING") await call("POST", "/api/v1/driver-profiles/go-offline", (await signIn(driver)).token);
  }
}

async function fillStar() {
  const { token, id } = await signIn(STAR);
  // A cart needs an open store: these two close right after
  for (const store of CLOSED) await call("POST", "/api/v1/restaurants/open", (await signIn(`owner.${store}`)).token);
  const carts = await call("GET", "/api/v1/carts/my-carts", token);
  for (const [store, count] of Object.entries(CARTS)) {
    if (carts.some((cart) => cart.restaurant?.id === STORES[store])) continue;
    const items = await pick(store, count);
    await call("POST", "/api/v1/carts", token, {
      restaurant: { id: STORES[store] },
      cartItems: items.map(({ dish, quantity, options }) => ({ dish, quantity, cartItemOptions: options.map((option) => ({ menuOption: { id: option.id } })) })),
    });
  }
  for (const store of CLOSED) await call("POST", "/api/v1/restaurants/close", (await signIn(`owner.${store}`)).token);
  const liked = await call("GET", "/api/v1/favorites/my-favorites", token);
  for (const store of FAVOURITES)
    if (!liked.some(({ restaurant }) => restaurant.id === STORES[store])) await call("POST", "/api/v1/favorites", token, { customer: { id }, restaurant: { id: STORES[store] } });
  const saved = await call("GET", "/api/v1/addresses/me", token);
  for (const address of ADDRESSES) if (!saved.some(({ label }) => label === address.label)) await call("POST", "/api/v1/addresses/me", token, address);
  console.log(`${STAR}: carts, favourites and addresses are there; closed stores: ${CLOSED.join(", ")}`);
}

const only = args.includes("--only") ? args[args.indexOf("--only") + 1] : null;
const plan = (args.includes("--timed") ? TIMED : LASTING).filter(([customer]) => !only || customer === only);
let failed = 0;
// One after the other: only one free driver at a time, so that every order gets the one it is meant for
for (const line of plan) await run(line).catch((error) => { failed++; console.error(`✗ ${line[0]} → ${line[1]}: ${error.message}`); });
if (!args.includes("--timed") && (!only || only === STAR)) await fillStar().catch((error) => { failed++; console.error(`✗ ${STAR}: ${error.message}`); });
process.exit(failed ? 1 : 0);
