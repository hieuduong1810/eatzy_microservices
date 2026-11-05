// Pure configuration/contract helpers: runnable with Node; no HTTP or credentials logged.
export function number(env, key, fallback, min, max) {
  const value = Number(env[key] === undefined ? fallback : env[key]);
  if (!Number.isFinite(value) || value < min || value > max) throw new Error(`Invalid ${key}`);
  return value;
}

export function configuration(env) {
  const baseUrl = (env.BASE_URL || 'http://localhost:8080').replace(/\/+$/, '');
  const match = /^(https?):\/\/([^/?#]+)$/.exec(baseUrl);
  if (!match || match[2].includes('@')) throw new Error('BASE_URL must be an HTTP origin without credentials/path');
  const local = /^(localhost|127\.0\.0\.1|\[::1\])(:\d+)?$/i.test(match[2]);
  if (!local && !(env.TARGET_ENV === 'isolated' && env.ALLOW_NONLOCAL === 'true')) {
    throw new Error('Non-loopback target requires TARGET_ENV=isolated and ALLOW_NONLOCAL=true');
  }
  const profile = env.PROFILE || 'smoke';
  const workload = env.WORKLOAD || 'read';
  if (!['smoke', 'load', 'arrival', 'stress', 'spike', 'soak'].includes(profile)) throw new Error('Invalid PROFILE');
  if (!['read', 'authenticated', 'cart-write'].includes(workload)) throw new Error('Invalid WORKLOAD');
  if (workload === 'cart-write' && env.ALLOW_CART_WRITES !== 'true') throw new Error('Cart writes require ALLOW_CART_WRITES=true');
  const maxVUs = number(env, 'MAX_VUS', profile === 'smoke' ? 1 : 1000, 1, 1000);
  if (!Number.isInteger(maxVUs)) throw new Error('MAX_VUS must be an integer');
  const vus = number(env, 'VUS', Math.min(100, maxVUs), 1, maxVUs);
  if (!Number.isInteger(vus)) throw new Error('VUS must be an integer');
  const stages = [100, 300, 500, 1000].filter(v => v <= maxVUs);
  if (!stages.includes(maxVUs)) stages.push(maxVUs);
  const step = env.STEP_DURATION || '2m';
  const hold = env.HOLD_DURATION || '3m';
  const timeouts = { gracefulStop: '30s', exec: 'journey' };
  let scenario;
  if (profile === 'smoke') scenario = { ...timeouts, executor: 'shared-iterations', vus: 1, iterations: 4, maxDuration: '2m' };
  if (profile === 'load' || profile === 'stress') scenario = {
    ...timeouts, executor: 'ramping-vus', startVUs: 0, gracefulRampDown: '30s',
    stages: [...stages.flatMap(target => [{ target, duration: step }, { target, duration: hold }]), { target: 0, duration: step }],
  };
  if (profile === 'spike') scenario = {
    ...timeouts, executor: 'ramping-vus', startVUs: 1, gracefulRampDown: '30s',
    stages: [{ target: Math.min(10, maxVUs), duration: '1m' }, { target: maxVUs, duration: '10s' },
      { target: maxVUs, duration: hold }, { target: 1, duration: '10s' }, { target: 1, duration: '2m' }],
  };
  if (profile === 'soak') scenario = { ...timeouts, executor: 'constant-vus', vus, duration: env.DURATION || '30m' };
  const rate = number(env, 'RATE', 10, 1, 1000);
  if (!Number.isInteger(rate)) throw new Error('RATE must be an integer');
  if (profile === 'arrival') scenario = {
    ...timeouts, executor: 'constant-arrival-rate', rate, timeUnit: '1s',
    duration: env.DURATION || '5m', preAllocatedVUs: Math.min(vus, maxVUs), maxVUs,
  };
  const delayAbortEval = env.ABORT_DELAY || '30s';
  const threshold = expression => [{ threshold: expression, abortOnFail: true, delayAbortEval }];
  const thresholds = {
    http_req_failed: threshold(`rate<${number(env, 'MAX_ERROR_RATE', 0.01, 0.000001, 0.5)}`),
    business_failures: threshold('rate<0.01'),
    checks: ['rate>0.99'],
    'http_req_duration{kind:read}': threshold(`p(95)<${number(env, 'READ_P95_MS', 800, 1, 60000)}`),
  };
  thresholds['http_req_duration{kind:read}'].push({ threshold: `p(99)<${number(env, 'READ_P99_MS', 1500, 1, 60000)}`, abortOnFail: true, delayAbortEval });
  if (workload === 'cart-write') {
    thresholds['http_req_duration{kind:write}'] = threshold(`p(95)<${number(env, 'WRITE_P95_MS', 1500, 1, 60000)}`);
    thresholds['http_req_duration{kind:write}'].push({ threshold: `p(99)<${number(env, 'WRITE_P99_MS', 2500, 1, 60000)}`, abortOnFail: true, delayAbortEval });
  }
  if (profile === 'arrival') thresholds.dropped_iterations = ['count==0'];
  return { baseUrl, profile, workload, includeNearby: env.INCLUDE_NEARBY === 'true', maxVUs: profile === 'smoke' ? 1 : profile === 'soak' ? vus : maxVUs,
    thinkSeconds: number(env, 'THINK_SECONDS', 2, 0, 60), requestTimeout: env.REQUEST_TIMEOUT || '10s',
    options: { scenarios: { [profile]: scenario }, thresholds, discardResponseBodies: false,
      setupTimeout: '60s', summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
      systemTags: ['status', 'method', 'name', 'scenario', 'expected_response'] } };
}

export function validateFixtures(fixture, config) {
  if (!Array.isArray(fixture.restaurants) || !fixture.restaurants.length) throw new Error('Fixtures need restaurants');
  for (const restaurant of fixture.restaurants) {
    if (!Number.isSafeInteger(restaurant.id) || restaurant.id < 1 || !Number.isSafeInteger(restaurant.dishId) || restaurant.dishId < 1) throw new Error('Invalid restaurant/dish ID');
    if (restaurant.latitude !== undefined && (!Number.isFinite(restaurant.latitude) || Math.abs(restaurant.latitude) > 90)) throw new Error('Invalid latitude');
    if (restaurant.longitude !== undefined && (!Number.isFinite(restaurant.longitude) || Math.abs(restaurant.longitude) > 180)) throw new Error('Invalid longitude');
  }
  if (config.workload === 'read') return;
  if (!Array.isArray(fixture.users) || fixture.users.length < config.maxVUs) throw new Error(`Need at least ${config.maxVUs} distinct dedicated test users`);
  if (new Set(fixture.users.map(u => u.userId)).size !== fixture.users.length || new Set(fixture.users.map(u => u.accessToken)).size !== fixture.users.length) throw new Error('User/token fixtures must be unique');
  for (const user of fixture.users) {
    if (!Number.isSafeInteger(user.userId) || user.userId < 1 || typeof user.accessToken !== 'string' || !user.accessToken || user.accessToken.startsWith('REPLACE_')) throw new Error('Invalid user/token fixture');
  }
}

export function envelope(response, expectedStatus = 200) {
  if (response.status !== expectedStatus) return null;
  let body;
  try { body = response.json(); } catch (_) { return null; }
  if (!body || body.statusCode !== expectedStatus || body.error) return null;
  return body;
}

export function paginated(data) {
  return !!data && !!data.meta && Number.isInteger(data.meta.page) && data.meta.page >= 1 &&
    Number.isInteger(data.meta.total) && data.meta.total >= 0 && Array.isArray(data.result);
}

export function validCart(cart, userId, restaurantId, dishId, quantity) {
  return !!cart && Number.isSafeInteger(cart.id) && cart.id > 0 && cart.customer?.id === userId &&
    cart.restaurant?.id === restaurantId && Array.isArray(cart.cartItems) && cart.cartItems.length === 1 &&
    cart.cartItems[0].dish?.id === dishId && cart.cartItems[0].quantity === quantity &&
    cart.cartTotal !== null && cart.cartItems[0].dish.price !== null &&
    Number.isFinite(Number(cart.cartTotal)) && Number(cart.cartTotal) >= 0 &&
    Number.isFinite(Number(cart.cartItems[0].dish.price)) && Number(cart.cartItems[0].dish.price) >= 0 &&
    Math.round(Number(cart.cartTotal) * 100) === Math.round(Number(cart.cartItems[0].dish.price) * quantity * 100);
}
