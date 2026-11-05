import test from 'node:test';
import assert from 'node:assert/strict';
import { configuration, validateFixtures, envelope, paginated, validCart } from './config.mjs';

test('target guard refuses remote hosts, credentials, paths and accidental writes', () => {
  for (const BASE_URL of ['https://example.com', 'http://user:pass@localhost:8080', 'http://localhost:8080/api', 'ftp://localhost', 'http://localhost:8080?x=1']) {
    assert.throws(() => configuration({ BASE_URL }));
  }
  assert.throws(() => configuration({ WORKLOAD: 'cart-write' }));
  assert.equal(configuration({ BASE_URL: 'http://[::1]:8080' }).baseUrl, 'http://[::1]:8080');
  assert.equal(configuration({}).includeNearby, false);
  assert.equal(configuration({ INCLUDE_NEARBY: 'true' }).includeNearby, true);
});

test('profiles enforce cap and retain open arrival model plus dropped-iteration gate', () => {
  const load = configuration({ PROFILE: 'load', MAX_VUS: '500' });
  const stageTargets = load.options.scenarios.load.stages.map(s => s.target);
  assert.ok(stageTargets.includes(100) && stageTargets.includes(300) && stageTargets.includes(500));
  assert.ok(Math.max(...stageTargets) <= 500);
  const arrival = configuration({ PROFILE: 'arrival', MAX_VUS: '100', RATE: '5' });
  assert.equal(arrival.options.scenarios.arrival.executor, 'constant-arrival-rate');
  assert.equal(arrival.options.scenarios.arrival.rate, 5);
  assert.deepEqual(arrival.options.thresholds.dropped_iterations, ['count==0']);
  for (const profile of ['smoke','stress','spike','soak']) assert.ok(configuration({ PROFILE: profile, MAX_VUS: '20' }).options.scenarios[profile]);
  assert.throws(() => configuration({ MAX_VUS: '1001' }));
});

test('authenticated workloads reject shared accounts and insufficient users', () => {
  const config = configuration({ PROFILE: 'load', WORKLOAD: 'authenticated', MAX_VUS: '2' });
  const restaurants = [{ id: 1, dishId: 2 }];
  assert.throws(() => validateFixtures({ restaurants, users: [{ userId: 1, accessToken: 'abc' }] }, config));
  assert.throws(() => validateFixtures({ restaurants, users: [{ userId: 1, accessToken: 'abc' }, { userId: 1, accessToken: 'def' }] }, config));
  validateFixtures({ restaurants, users: [{ userId: 1, accessToken: 'abc' }, { userId: 2, accessToken: 'def' }] }, config);
});

test('HTTP 200 alone does not satisfy envelope or cart business contract', () => {
  assert.equal(envelope({ status: 200, json: () => ({ statusCode: 500, data: [] }) }), null);
  assert.equal(envelope({ status: 401, json: () => ({ statusCode: 200, data: [] }) }), null);
  assert.equal(paginated({ meta: { page: 0, total: 10 }, result: [] }), false);
  assert.equal(paginated({ meta: { page: 1, total: 10 }, result: [] }), true);
  const cart = { id: 10, customer: { id: 1 }, restaurant: { id: 2 }, cartItems: [{ dish: { id: 3, price: '10000.00' }, quantity: 2 }], cartTotal: '20000.00' };
  assert.equal(validCart(cart, 1, 2, 3, 2), true);
  assert.equal(validCart(cart, 9, 2, 3, 2), false);
  assert.equal(validCart({ ...cart, cartTotal: '19999.00' }, 1, 2, 3, 2), false);
  assert.equal(validCart({ ...cart, cartItems: [...cart.cartItems, ...cart.cartItems] }, 1, 2, 3, 2), false);
});
