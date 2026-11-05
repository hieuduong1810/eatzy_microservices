import http from 'k6/http';
import { check, fail } from 'k6';
import { configuration, validateFixtures, envelope } from './config.mjs';

const config = configuration({ ...__ENV, PROFILE: 'smoke', WORKLOAD: 'cart-write' });
const fixture = JSON.parse(open(__ENV.FIXTURE_FILE || './private/fixtures.json'));
validateFixtures(fixture, config);
export const options = { vus: 1, iterations: 1, thresholds: { checks: ['rate==1'] } };

export default function () {
  for (const user of fixture.users) {
    const params = { headers: { Authorization: `Bearer ${user.accessToken}`, 'Content-Type': 'application/json' }, timeout: '10s', redirects: 0 };
    const account = envelope(http.get(`${config.baseUrl}/api/v1/auth/account`, params));
    if (account?.data?.user?.id !== user.userId) fail('Cleanup refused: account identity mismatch');
    const carts = envelope(http.get(`${config.baseUrl}/api/v1/carts/my-carts`, params));
    if (!Array.isArray(carts?.data)) fail('Cleanup refused: cannot inspect carts');
    for (const cart of carts.data) {
      const owned = cart.customer?.id === user.userId;
      const seeded = fixture.restaurants.find(r => r.id === cart.restaurant?.id);
      const matches = seeded && Array.isArray(cart.cartItems) && cart.cartItems.length === 1 && cart.cartItems[0].dish?.id === seeded.dishId && [1, 2, 3].includes(cart.cartItems[0].quantity);
      if (!owned || !matches) fail('Cleanup refused: cart does not match isolated load-test fixture; inspect manually');
      const response = http.post(`${config.baseUrl}/api/v1/carts`, JSON.stringify({ restaurant: { id: seeded.id }, cartItems: [] }), params);
      check(response, { 'fixture cart cleared': r => r.status === 200 });
    }
    const after = envelope(http.get(`${config.baseUrl}/api/v1/carts/my-carts`, params));
    check(after, { 'fixture account has no remaining carts': r => Array.isArray(r?.data) && r.data.length === 0 });
  }
}
