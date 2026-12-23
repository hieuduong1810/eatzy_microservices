import http from 'k6/http';
import { check, sleep, fail } from 'k6';
import exec from 'k6/execution';
import { SharedArray } from 'k6/data';
import { Rate, Trend } from 'k6/metrics';
import { configuration, validateFixtures, envelope, paginated, validCart } from './config.mjs';

const config = configuration(__ENV);
const fixture = new SharedArray('fixture', () => [JSON.parse(open(__ENV.FIXTURE_FILE || './private/fixtures.json'))])[0];
validateFixtures(fixture, config);
export const options = config.options;
const businessFailures = new Rate('business_failures');
const journeyDuration = new Trend('journey_duration', true);
const catalogDurations = {
  'GET restaurants': new Trend('catalog_list_duration', true),
  'GET restaurant/detail': new Trend('catalog_detail_duration', true),
  'GET restaurant/menu': new Trend('catalog_menu_duration', true),
  'GET dish': new Trend('catalog_dish_duration', true),
  'GET restaurants/nearby': new Trend('catalog_nearby_duration', true),
};
let initialized = false;

function request(method, path, name, user, body, kind = 'read') {
  const response = http.request(method, `${config.baseUrl}${path}`, body === undefined ? null : JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', ...(user ? { Authorization: `Bearer ${user.accessToken}` } : {}) },
    tags: { name, kind }, timeout: config.requestTimeout, redirects: 0,
  });
  catalogDurations[name]?.add(response.timings.duration);
  return response;
}

function verified(response, name, predicate, expected = 200) {
  const wrapped = envelope(response, expected);
  let valid = false;
  try { valid = wrapped !== null && predicate(wrapped.data); } catch (_) { valid = false; }
  check(response, { [name]: () => valid });
  businessFailures.add(!valid);
  return valid ? wrapped.data : null;
}

function carts(user) {
  return verified(request('GET', '/api/v1/carts/my-carts', 'GET carts/my-carts', user), 'cart list belongs to user',
    data => Array.isArray(data) && data.every(cart => cart.customer?.id === user.userId));
}

function initializeUser(user) {
  if (initialized || !user) return;
  const account = verified(request('GET', '/api/v1/auth/account', 'GET auth/account', user), 'token matches fixture user', data => data?.user?.id === user.userId);
  if (!account) fail('Account preflight failed; renew isolated test fixtures');
  if (config.workload === 'cart-write') {
    const original = carts(user);
    if (!original || original.length !== 0) fail('Cart-write requires an empty dedicated test account');
  }
  initialized = true;
}

export function setup() {
  const restaurant = fixture.restaurants[0];
  const list = verified(request('GET', '/api/v1/restaurants?page=1&size=20', 'GET restaurants'), 'restaurant pagination and seeded records', data => paginated(data) && data.meta.total > 0 && data.result.length > 0);
  const menu = verified(request('GET', `/api/v1/restaurants/${restaurant.id}/menu`, 'GET restaurant/menu'), 'fixture dish is in menu', data => data?.id === restaurant.id && Array.isArray(data.dishes) && data.dishes.some(category => Array.isArray(category.dishes) && category.dishes.some(dish => dish.id === restaurant.dishId)));
  if (!list || !menu) throw new Error('Dataset/API preflight failed; no load started');
  console.log(`Preflight OK; profile=${config.profile}; workload=${config.workload}; maxVUs=${config.maxVUs}. No capacity claim until metrics are reviewed.`);
}

function browse(restaurant, user) {
  const pick = config.profile === 'smoke' ? [0, 0.5, 0.8, 0.95][exec.vu.iterationInScenario % 4] : Math.random();
  if (pick < 0.4) {
    verified(request('GET', '/api/v1/restaurants?page=1&size=20', 'GET restaurants', user), 'valid restaurant page', data => paginated(data) && data.result.length > 0);
  } else if (pick < 0.65) {
    if (!config.includeNearby) {
      verified(request('GET', `/api/v1/restaurants/${restaurant.id}`, 'GET restaurant/detail', user), 'valid requested restaurant', data => data?.id === restaurant.id);
      return;
    }
    // Keep search reads separate from explicit click analytics in this workload.
    const query = `keyword=${encodeURIComponent(user ? '' : (restaurant.keyword || ''))}&latitude=${restaurant.latitude ?? 10.7769}&longitude=${restaurant.longitude ?? 106.7009}&page=1&size=20`;
    verified(request('GET', `/api/v1/restaurants/nearby?${query}`, 'GET restaurants/nearby', user), 'valid nearby search page', paginated);
  } else if (pick < 0.9) {
    verified(request('GET', `/api/v1/restaurants/${restaurant.id}/menu`, 'GET restaurant/menu', user), 'valid menu for requested restaurant', data => data?.id === restaurant.id && Array.isArray(data.dishes));
  } else {
    verified(request('GET', `/api/v1/dishes/${restaurant.dishId}`, 'GET dish', user), 'valid requested dish and price', data => data?.id === restaurant.dishId && data.price !== null && Number.isFinite(Number(data.price)) && Number(data.price) >= 0);
  }
}

function clearCart(user, restaurant) {
  const result = request('POST', '/api/v1/carts', 'POST carts/clear', user, { restaurant: { id: restaurant.id }, cartItems: [] }, 'write');
  // The controller returns an empty HTTP 200 body when deleting an empty cart.
  const ok = result.status === 200 && (!result.body || envelope(result)?.data == null);
  check(result, { 'clear cart accepted': () => ok });
  businessFailures.add(!ok);
  return ok;
}

export function journey() {
  const started = Date.now();
  const user = config.workload === 'read' ? null : fixture.users[exec.vu.idInTest - 1];
  const restaurant = fixture.restaurants[Math.floor(Math.random() * fixture.restaurants.length)];
  initializeUser(user);
  try {
    browse(restaurant, user);
    if (config.workload === 'authenticated') {
      if (Math.random() < 0.5) carts(user);
      else verified(request('GET', '/api/v1/orders/my-customer?page=1&size=20', 'GET orders/my-customer', user), 'valid own order page', paginated);
    }
    if (config.workload === 'cart-write') {
      const quantity = 1 + (exec.vu.iterationInScenario % 3);
      const body = { restaurant: { id: restaurant.id }, cartItems: [{ dish: { id: restaurant.dishId }, quantity, cartItemOptions: [] }] };
      const saved = verified(request('POST', '/api/v1/carts', 'POST carts/save', user, body, 'write'), 'saved cart matches customer/restaurant/dish/quantity', data => validCart(data, user.userId, restaurant.id, restaurant.dishId, quantity));
      const all = carts(user);
      const exact = !!saved && !!all && all.length === 1 && validCart(all[0], user.userId, restaurant.id, restaurant.dishId, quantity) && all[0].id === saved.id;
      check(null, { 'persisted cart has no duplicate and exact contents': () => exact });
      businessFailures.add(!exact);
    }
  } finally {
    if (config.workload === 'cart-write') {
      clearCart(user, restaurant);
      const remaining = carts(user);
      const empty = remaining !== null && remaining.length === 0;
      check(null, { 'cart cleanup verified': () => empty });
      businessFailures.add(!empty);
    }
    journeyDuration.add(Date.now() - started);
  }
  // Arrival RATE is journeys/sec; its executor controls pacing without sleep.
  if (config.profile !== 'arrival' && config.thinkSeconds > 0) sleep(config.thinkSeconds * (0.5 + Math.random()));
}

export function handleSummary(data) {
  const metrics = data.metrics;
  const duration = metrics.http_req_duration?.values || {};
  const facts = `HTTP count=${metrics.http_reqs?.values?.count ?? 'n/a'}, rate=${metrics.http_reqs?.values?.rate ?? 'n/a'}/s; p95=${duration['p(95)'] ?? 'n/a'}ms; p99=${duration['p(99)'] ?? 'n/a'}ms; HTTP failure rate=${metrics.http_req_failed?.values?.rate ?? 'n/a'}; business failure rate=${metrics.business_failures?.values?.rate ?? 'n/a'}.`;
  return {
    'results/summary.json': JSON.stringify({
      capturedAt: new Date().toISOString(), profile: config.profile, workload: config.workload,
      maxVUs: config.maxVUs, note: 'Review actual achieved load, thresholds, dataset and server metrics before capacity conclusions.',
      metrics: data.metrics, state: data.state,
    }, null, 2),
    stdout: `Completed ${config.profile}/${config.workload}. ${facts}\nReview results/summary.json, plateau time series and k6 exit code; this is not a capacity certificate.\n`,
  };
}
