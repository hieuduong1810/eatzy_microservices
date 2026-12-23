// Native STOMP test client. Requires Node with the built-in WebSocket API; no app/browser state.
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const directory = path.dirname(path.resolve(process.argv[2]));
const plan = JSON.parse(fs.readFileSync(process.argv[2], 'utf8'));
const sockets = [];
let phase = 'connect';
const tick = ms => new Promise(resolve => setTimeout(resolve, ms));
function signal(name) {
  const file = path.join(directory, name);
  fs.writeFileSync(file + '.pending', 'ready');
  fs.renameSync(file + '.pending', file);
}
async function waitFor(predicate, name, timeout = 20000) {
  const until = Date.now() + timeout;
  while (!predicate()) {
    if (Date.now() >= until) throw new Error('Timed out: ' + name);
    await tick(25);
  }
}
function localUrl(value, protocol) {
  const url = new URL(value);
  assert.equal(url.protocol, protocol);
  assert.ok(['127.0.0.1', 'localhost'].includes(url.hostname));
  return value;
}
async function connect(url, token) {
  const socket = new WebSocket(localUrl(url, 'ws:'), ['v12.stomp']);
  const client = { socket, messages: [], closed: false };
  sockets.push(client);
  let buffer = '', failure;
  const connected = new Promise((resolve, reject) => {
    failure = reject;
    socket.addEventListener('open', () => socket.send(
      `CONNECT\naccept-version:1.2\nheart-beat:0,0\nAuthorization:Bearer ${token}\n\n\0`));
    socket.addEventListener('error', () => reject(new Error('WebSocket transport failure')));
    socket.addEventListener('message', event => {
      try {
        buffer += typeof event.data === 'string' ? event.data : Buffer.from(event.data).toString('utf8');
        if (buffer.length > 1048576) throw new Error('Oversized STOMP frame');
        let end;
        while ((end = buffer.indexOf('\0')) >= 0) {
          const frame = buffer.slice(0, end).trimStart(); buffer = buffer.slice(end + 1);
          if (frame.startsWith('CONNECTED\n')) {
            socket.send('SUBSCRIBE\nid:orders\ndestination:/user/queue/orders\nack:auto\n\n\0');
            resolve(client);
          } else if (frame.startsWith('MESSAGE\n')) {
            const body = frame.slice(frame.indexOf('\n\n') + 2);
            client.messages.push(JSON.parse(body));
            if (client.messages.length > 128) throw new Error('Unexpected notification flood');
          } else if (frame.startsWith('ERROR\n')) reject(new Error('STOMP authentication/protocol failure'));
        }
      } catch { reject(new Error('Invalid STOMP response')); }
    });
  });
  socket.addEventListener('close', () => { client.closed = true; failure(new Error('Socket closed')); });
  return Promise.race([connected, tick(20000).then(() => { throw new Error('CONNECT timeout'); })]);
}
function has(client, marker) { return client.messages.some(message => message.data?.smokeMarker === marker); }
function message(client, marker) { return client.messages.find(value => value.data?.smokeMarker === marker); }
async function request(token, suffix, method = 'GET') {
  const response = await fetch(localUrl(plan.api, 'http:') + suffix, {
    method, headers: { Authorization: `Bearer ${token}` }, redirect: 'error', signal: AbortSignal.timeout(10000),
  });
  if (method === 'PUT') {
    assert.equal(response.status, 204); assert.equal(await response.text(), ''); return;
  }
  assert.equal(response.status, 200);
  const body = await response.json(); assert.equal(body.statusCode, 200); return body.data;
}
async function main() {
  assert.equal(typeof WebSocket, 'function');
  const [a1, a2, b] = await Promise.all([
    connect(plan.first, plan.firstToken), connect(plan.second, plan.firstToken), connect(plan.second, plan.secondToken),
  ]);
  signal('clients.connected');
  phase = 'replica-subscriptions';
  await waitFor(() => has(a1, 'probe') && has(a2, 'probe'), 'subscriptions ready on both replicas');
  signal('probe.received');
  phase = 'broadcast';
  await waitFor(() => has(a1, 'broadcast') && has(a2, 'broadcast'), 'one event reaches both replicas');
  assert.equal(message(a1, 'broadcast').notificationId, message(a2, 'broadcast').notificationId);
  assert.ok(message(a1, 'broadcast').notificationId > 0);
  assert.equal(has(b, 'broadcast'), false);
  signal('broadcast.received');
  phase = 'recipient-isolation';
  await waitFor(() => has(b, 'private-beta'), 'second user own event');
  assert.equal(has(a1, 'private-beta'), false); assert.equal(has(a2, 'private-beta'), false);
  a2.socket.close(); await waitFor(() => a2.closed, 'second replica client closed');
  signal('client.offline');
  phase = 'offline-recovery';
  await waitFor(() => has(a1, 'offline'), 'offline event committed and published');
  const recovered = await connect(plan.second, plan.firstToken);
  const inbox = await request(plan.firstToken, '/api/v1/notifications?size=100');
  const offline = inbox.items.find(item => item.notification.data?.smokeMarker === 'offline');
  assert.ok(offline); assert.equal(offline.notification.notificationId, message(a1, 'offline').notificationId);
  assert.equal(offline.readAt, null);
  const foreignInbox = await request(plan.secondToken, '/api/v1/notifications?size=100');
  assert.equal(foreignInbox.items.some(item => item.id === offline.id), false);
  await request(plan.secondToken, `/api/v1/notifications/${offline.id}/read`, 'PUT');
  phase = 'inbox-ownership';
  const untouched = await request(plan.firstToken, '/api/v1/notifications?size=100');
  assert.equal(untouched.items.find(item => item.id === offline.id).readAt, null);
  await request(plan.firstToken, `/api/v1/notifications/${offline.id}/read`, 'PUT');
  const read = await request(plan.firstToken, '/api/v1/notifications?size=100');
  assert.ok(read.items.find(item => item.id === offline.id).readAt);
  assert.equal(recovered.closed, false);
  await tick(250); // Drain any in-flight frames before the final privacy assertions.
  assert.equal(has(b, 'broadcast'), false); assert.equal(has(b, 'offline'), false);
  assert.equal(has(b, 'wrong-owner'), false); assert.equal(b.closed, false);
  assert.equal(a1.messages.filter(value => value.data?.smokeMarker === 'broadcast').length, 1);
  assert.equal(a2.messages.filter(value => value.data?.smokeMarker === 'broadcast').length, 1);
  signal('client.passed');
  console.log('PASS two-replica native STOMP fanout, user isolation and offline inbox/read ownership');
}
main().then(() => { sockets.forEach(client => client.socket.close()); process.exit(0); }, () => {
  sockets.forEach(client => client.socket.close()); console.error('Realtime client failed at ' + phase + '; no token/payload output'); process.exit(1);
});
