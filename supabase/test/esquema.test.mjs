import assert from 'node:assert/strict';
import { randomUUID as id } from 'node:crypto';
import { crearBd } from './bd.mjs';
const { db, rpc } = await crearBd();
let n = 0; const ok = (m) => console.log(`ok ${++n} ${m}`);
const falla = (p, re) => assert.rejects(p, e => re.test(e.message) || assert.fail(e.message));
const op = (type, data, by) => ({ id: id(), type, data, ...(by ? { by } : {}) });
const sync = (t, ops = [], c = 0, l = 1000) => rpc('app_sync', { p_token: t, p_ops: ops, p_cursor: c, p_limit: l });
const mov = (client_id, type, cents, x = {}) => op('movement', { id: id(), client_id, card_code: 'RC-000001-AAAA', type, cents, note: '', at: Date.now(), ...(type === 'in' ? { usd_cents: cents, rate_cents: 100 } : {}), ...x });

assert.equal((await rpc('app_status')).has_users, false);
await falla(rpc('app_register_first', { p_name: 'M', p_username: 'master', p_password: 'corta' }), /8 caracteres/);
const M = await rpc('app_register_first', { p_name: 'Master', p_username: 'Master', p_password: 'clave-master' });
await falla(rpc('app_register_first', { p_name: 'X', p_username: 'otro', p_password: 'clave-otro1' }), /ya existe/);
ok('solo se crea un primer gerente');

for (const t of ['app_users', 'app_sessions', 'clients', 'cards', 'movements', 'app_settings', 'issued_cards', 'deleted_clients', 'client_access'])
  await falla(db.transaction(async x => { await x.exec('set local role anon'); await x.query(`select * from ${t}`); }), /permission denied/);
await falla(rpc('app_auth', { p_token: M.token }), /permission denied/);
await falla(rpc('app_apply_op', { u: null, op: {} }), /permission denied/);
ok('anon no lee tablas ni llama funciones internas');

// La API de Supabase (extension safeupdate) rechaza UPDATE y DELETE sin WHERE; aqui no esta cargada.
const cuerpos = (await db.query("select p.proname, p.prosrc from pg_proc p join pg_namespace n on n.oid = p.pronamespace where n.nspname = 'public' and p.proname like 'app\\_%'")).rows;
const escrituras = cuerpos.flatMap(f => [...f.prosrc.replace(/--.*$/gm, '').matchAll(/\b(?:update\s+[\w.]+(?:\s+(?:as\s+)?\w+)?\s+set\b|delete\s+from\b)[^;]*/gi)].map(m => [f.proname, m[0]]));
assert.ok(escrituras.length > 5);
assert.deepEqual(escrituras.filter(([, s]) => !/\bwhere\b/i.test(s)), []);
ok('todo UPDATE y DELETE de las funciones lleva WHERE');

await rpc('app_save_user', { p_token: M.token, p_id: null, p_name: 'Oper', p_username: 'oper', p_role: 'operator', p_active: true, p_password: 'clave-oper' });
let O = await rpc('app_login', { p_username: 'OPER', p_password: 'clave-oper' });
assert.equal(O.user.must_change, true);
await rpc('app_change_password', { p_token: O.token, p_current: 'clave-oper', p_new: 'nueva-oper' });
O = await rpc('app_login', { p_username: 'oper', p_password: 'nueva-oper', p_old_token: O.token });
assert.equal(O.user.must_change, false);
await falla(rpc('app_list_users', { p_token: O.token }), /gerente/);
await falla(rpc('app_save_user', { p_token: M.token, p_id: M.user.id, p_name: 'Master', p_username: 'master', p_role: 'operator', p_active: true, p_password: null }), /tu propia cuenta/);
await falla(sync(id()), /SESION_INVALIDA/);
ok('usuarios, roles y cambio de contraseña');

const a = id(), b = id();
let r = await sync(M.token, [op('client_create', { id: a, first_name: ' Ana ', last_name: 'Ruiz', at: Date.now() }), op('card_assign', { code: 'RC-000001-AAAA', client_id: a, at: Date.now() })]);
assert.ok(r.results.every(x => x.ok)); assert.equal(r.clients[0].first_name, 'Ana'); assert.equal(r.cards.length, 1);
r = await sync(M.token, [op('client_create', { id: b, first_name: 'Beto', last_name: 'Sosa', at: Date.now() }), op('card_assign', { code: 'rc-000001-aaaa', client_id: b, at: Date.now() })]);
assert.equal(r.results[0].ok, true); assert.match(r.results[1].error, /ya pertenece a Ana Ruiz/);
ok('una tarjeta no se asigna a dos clientes');

const m1 = mov(a, 'in', 500050), m2 = mov(a, 'out', 120025, { at: Date.now() + 9e8 });
r = await sync(M.token, [m1]); assert.ok(r.results[0].ok);
// m1 ya esta aplicado: repetirlo no tiene efecto, aunque lo envie quien no podria crearlo.
r = await sync(O.token, [m1, m2, m1]); assert.ok(r.results.every(x => x.ok));
r = await sync(O.token, [m1]);
assert.equal(r.movements.length, 2); assert.equal(r.movements.find(x => x.type === 'out').cents, 120025);
assert.ok(r.movements.every(x => x.at <= Date.now() + 1000)); assert.equal(r.movements.find(x => x.type === 'out').by, 'Oper');
ok('movimientos exactos al centavo, sin duplicados y sin fechas futuras');

r = await sync(O.token, [mov(a, 'out', 0), mov(a, 'otro', 5), mov(id(), 'in', 5), op('nada', {}), op('client_update', { id: a, first_name: 'X', last_name: 'Y', active: true }), op('card_assign', { code: 'RC-000009-ZZZZ', client_id: a }), mov(a, 'in', 100), op('client_create', { id: id(), first_name: 'X', last_name: 'Y' }), mov(a, 'out', 100)]);
assert.deepEqual(r.results.map(x => x.ok), [false, false, false, false, false, false, false, false, true]);
for (const i of [4, 5, 6, 7]) assert.match(r.results[i].error, /gerente/);
ok('una operación rechazada no bloquea a las demás; el vendedor solo retira');

r = await sync(M.token, [op('card_assign', { code: 'RC-000002-BBBB', client_id: a, at: Date.now() })]);
assert.ok(r.results[0].ok);
assert.deepEqual(r.cards.map(c => [c.code, c.active]).sort(), [['RC-000001-AAAA', false], ['RC-000002-BBBB', true]]);
r = await sync(M.token, [op('card_assign', { code: 'RC-000001-AAAA', client_id: b })]); assert.equal(r.results[0].ok, false);
ok('cambio de tarjeta: la vieja queda inactiva y no se reutiliza');

r = await sync(M.token, [mov(a, 'out', 9999999)]); assert.ok(r.results[0].ok);
r = await sync(M.token, [{ ...mov(b, 'in', 700), by: O.user.id }]);
assert.equal(r.movements.find(x => x.client_id === b).by, 'Oper');
r = await sync(O.token, [{ ...mov(b, 'out', 800), by: M.user.id }]);
assert.equal(r.movements.find(x => x.cents === 800).by, 'Oper');
ok('retiro sin conexión puede dejar saldo negativo; la autoría no se puede suplantar');

const k = id();
r = await sync(M.token, [op('client_create', { id: k, first_name: 'Caro', last_name: 'Díaz', phone: '+5353676370', whatsapp: '53676370', at: Date.now() }), mov(k, 'in', 5000)]);
assert.ok(r.results.every(x => x.ok)); assert.equal(r.clients.find(x => x.id === k).phone, '+5353676370');
r = await sync(M.token, [op('client_update', { id: k, first_name: 'Carla', last_name: 'Díaz', active: true })]);
assert.deepEqual([r.clients.find(x => x.id === k)].map(x => [x.first_name, x.phone, x.whatsapp]), [['Carla', '+5353676370', '53676370']]);
r = await sync(M.token, [op('client_update', { id: k, first_name: 'Carla', last_name: 'Díaz', phone: '', whatsapp: 'abc', active: true })]); assert.equal(r.results[0].ok, false);
r = await sync(M.token, [op('client_update', { id: k, first_name: 'Carla', last_name: 'Díaz', phone: '', whatsapp: '', active: true })]); assert.equal(r.clients.find(x => x.id === k).phone, '');
ok('teléfono y WhatsApp opcionales; la app 1.0 no los borra');

const r1 = mov(k, 'out', 5000, { strict: true }), r2 = mov(k, 'out', 5000, { strict: true });
const [x1, x2] = await Promise.all([sync(M.token, [r1]), sync(O.token, [r2])]);
assert.deepEqual([x1.results[0].ok, x2.results[0].ok].sort(), [false, true]);
assert.match((x1.results[0].ok ? x2 : x1).results[0].error, /^Saldo insuficiente\. Disponible: 0\.00 CUP$/);
r = await sync(M.token, [x1.results[0].ok ? r1 : r2]); assert.equal(r.results[0].ok, true);
assert.equal(r.movements.filter(x => x.client_id === k && x.type === 'out').length, 1);
ok('saldo 50 y dos retiros de 50 a la vez: solo pasa uno');

let c = 0, vistos = new Set(), vueltas = 0;
do { r = await sync(O.token, [], c, 2); for (const k of ['clients', 'cards', 'movements']) r[k].forEach(x => vistos.add(x.id ?? x.code)); c = r.cursor; vueltas++; } while (r.more && vueltas < 50);
const t = await sync(O.token); assert.equal(vistos.size, t.clients.length + t.cards.length + t.movements.length); assert.ok(vueltas > 3);
r = await sync(O.token, [], c); assert.equal(r.clients.length + r.cards.length + r.movements.length, 0); assert.equal(r.cursor, c);
ok('descarga por páginas completa y sin repetir');

const cambio = (usd_cents, rate_cents, fee_bp, cents) => mov(k, 'in', cents, { usd_cents, rate_cents, fee_bp });
r = await sync(M.token, [cambio(5000, 95000, 500, 4512500), cambio(2000, 95050, undefined, 1901000), cambio(1001, 95000, 500, 903450), cambio(1000, 95000, 0, 950000)]);
assert.ok(r.results.every(x => x.ok), JSON.stringify(r.results)); assert.equal(r.settings.opening_fee_bp, 500);
const ap = r.movements.find(x => x.cents === 4512500); assert.deepEqual([ap.usd_cents, ap.rate_cents, ap.fee_bp], [5000, 95000, 500]);
assert.equal(r.movements.find(x => x.cents === 1901000).fee_bp, null);
r = await sync(M.token, [cambio(5000, 95000, 500, 4750000), cambio(5000, 95000, 10000, 0), cambio(5000, 0, undefined, 0), mov(k, 'in', 5000, { usd_cents: undefined, rate_cents: undefined })]);
assert.deepEqual(r.results.map(x => x.ok), [false, false, false, false]); assert.match(r.results[0].error, /no coincide/); assert.match(r.results[3].error, /Actualiza/);
await falla(rpc('app_save_settings', { p_token: O.token, p_opening_fee_bp: 0, p_opening_usd_cents: 5000 }), /gerente/);
await falla(rpc('app_save_settings', { p_token: M.token, p_opening_fee_bp: 10000, p_opening_usd_cents: 5000 }), /entre 0 y/);
await falla(rpc('app_save_settings', { p_token: M.token, p_opening_fee_bp: 500, p_opening_usd_cents: 0 }), /mayor que cero/);
assert.equal(r.settings.opening_usd_cents, 5000);
await rpc('app_save_settings', { p_token: M.token, p_opening_fee_bp: 750, p_opening_usd_cents: 2550 }); assert.deepEqual((await sync(O.token)).settings, { opening_fee_bp: 750, opening_usd_cents: 2550, rate_cents: null, totals_from: null });
const conf = (p_rate_cents, t = M) => rpc('app_save_settings', { p_token: t.token, p_opening_fee_bp: 750, p_opening_usd_cents: 2550, p_rate_cents });
await falla(conf(0), /tasa de cambio debe/); await falla(conf(95050, O), /gerente/); await falla(rpc('app_settings_json'), /permission denied/);
assert.equal((await conf(95050)).rate_cents, 95050); assert.equal((await sync(O.token)).settings.rate_cents, 95050);
// Una app anterior guarda sin enviar la tasa: no se borra.
assert.equal((await rpc('app_save_settings', { p_token: M.token, p_opening_fee_bp: 750, p_opening_usd_cents: 2550 })).rate_cents, 95050);
const cuantos = (await sync(O.token)).movements.length;
await falla(rpc('app_reset_totals', { p_token: O.token }), /gerente/); await falla(rpc('app_reset_totals', { p_token: id() }), /SESION_INVALIDA/);
const corte = (await rpc('app_reset_totals', { p_token: M.token })).totals_from; assert.ok(Math.abs(corte - Date.now()) < 5000);
r = await sync(O.token); assert.deepEqual(r.settings, { opening_fee_bp: 750, opening_usd_cents: 2550, rate_cents: 95050, totals_from: corte }); assert.equal(r.movements.length, cuantos);
assert.equal((await conf(95050)).totals_from, corte);
ok('reiniciar totales: solo el gerente, llega a todos y no toca los movimientos');
ok('USD a CUP con tasa y apertura; el servidor repite la cuenta; configuración solo del gerente');

const e1 = id(), e2 = id(), viejo = mov(e1, 'in', 5000);
r = await sync(M.token, [op('client_create', { id: e1, first_name: 'Eva', last_name: 'Paz' }), op('card_assign', { code: 'RC-000050-EEEE', client_id: e1 }), op('card_assign', { code: 'RC-000051-EEEE', client_id: e1 }), viejo]); assert.ok(r.results.every(x => x.ok));
const antes = r.cursor;
r = await sync(O.token, [op('client_delete', { id: e1 })]); assert.match(r.results[0].error, /gerente/);
r = await sync(M.token, [op('client_delete', { id: id() }), op('client_delete', { id: e1, at: Date.now() }), op('client_delete', { id: e1, at: Date.now() })]); assert.deepEqual(r.results.map(x => x.ok), [false, true, true]);
r = await sync(M.token, [op('client_create', { id: e2, first_name: 'Leo', last_name: 'Gil' }), op('card_assign', { code: 'RC-000051-EEEE', client_id: e2 }), op('card_assign', { code: 'RC-000050-EEEE', client_id: e1 }), mov(e1, 'out', 100), viejo], antes);
// El movimiento viejo, reenviado, ya no se aplica: no puede quedar suelto.
assert.deepEqual(r.results.map(x => x.ok), [true, true, false, false, false]); for (const i of [2, 3, 4]) assert.match(r.results[i].error, /eliminado/);
assert.deepEqual(r.clients.find(x => x.id === e1), { id: e1, first_name: '', last_name: '', phone: '', whatsapp: '', pin: null, active: false, deleted: true, created_at: 0 }); assert.equal(r.cards.find(x => x.code === 'RC-000051-EEEE').client_id, e2);
r = await sync(M.token, [op('client_update', { id: e1, first_name: 'Eva', last_name: 'Paz', active: true })]); assert.match(r.results[0].error, /eliminado/); assert.equal(r.movements.filter(x => x.client_id === e1).length, 0);
r = await sync(M.token, [op('client_create', { id: e1, first_name: 'Eva', last_name: 'Paz' })]); assert.ok(r.results[0].ok); assert.deepEqual(r.clients.filter(x => x.id === e1).map(x => x.deleted), [true]);
const quedan = async (bd, i) => (await bd.query('select (select count(*) from clients where id = $1)::int c, (select count(*) from cards where client_id = $1)::int k, (select count(*) from movements where client_id = $1)::int m, (select count(*) from deleted_clients where id = $1)::int d', [i])).rows[0];
assert.deepEqual(await quedan(db, e1), { c: 0, k: 0, m: 0, d: 1 }); assert.deepEqual(await quedan(db, e2), { c: 1, k: 1, m: 0, d: 0 });
let pag = [], cur = 0; do { r = await sync(O.token, [], cur, 1); pag.push(...r.clients.filter(x => x.deleted)); cur = r.cursor; } while (r.more); assert.deepEqual(pag.map(x => x.id), [e1]);
ok('eliminar cliente: solo el gerente, borra tarjetas y movimientos, avisa a los demás y no reaparece');

// Migracion 011 sobre una base en uso, con un cliente ya eliminado y otro vivo.
{
  const v = id(), w = id(); let tok, cursor;
  const nueva = await crearBd({ '011_borrar_cliente.sql': async x => {
    const f = async (sql, p) => (await x.query(sql, p)).rows[0].r;
    tok = (await f("select app_register_first('M', 'master', 'clave-master') r")).token;
    const ops = [v, w].flatMap((c, i) => [op('client_create', { id: c, first_name: 'Ana', last_name: 'Sol', pin: '123' + i }), op('card_assign', { code: 'RC-00000' + i + '-AAAA', client_id: c }), mov(c, 'in', 5000)]);
    const a = await f('select app_sync($1, $2) r', [tok, JSON.stringify([...ops, op('client_delete', { id: v })])]); assert.ok(a.results.every(y => y.ok)); cursor = a.cursor;
    assert.equal((await x.query('select 1 from movements where client_id = $1', [v])).rows.length, 1);
  } });
  assert.deepEqual(await quedan(nueva.db, v), { c: 0, k: 0, m: 0, d: 1 }); assert.deepEqual(await quedan(nueva.db, w), { c: 1, k: 1, m: 1, d: 0 });
  const a = await nueva.rpc('app_sync', { p_token: tok, p_ops: [], p_cursor: cursor }); assert.deepEqual([a.clients.map(x => [x.id, x.deleted]), a.cards.length, a.movements.length], [[[v, true]], 0, 0]);
}
ok('la migración borra a los ya eliminados, avisa a los teléfonos y no toca a los demás');

const p1 = id(), p2 = id(), alta = (i, pin) => op('client_create', { id: i, first_name: 'Pía', last_name: 'Sol', pin });
const cambia = (pin, i = p1) => op('client_update', { id: i, first_name: 'Pía', last_name: 'Sol', active: true, pin });
const pin = async i => (await sync(O.token)).clients.find(x => x.id === i).pin;
r = await sync(M.token, [alta(p1, '0482'), alta(p2), alta(id(), '12a4'), alta(id(), '12345')]); r.results.push(...(await sync(O.token, [cambia('1111')])).results);
assert.deepEqual(r.results.map(x => x.ok), [true, true, false, false, false]); assert.equal(await pin(p1), '0482'); assert.equal(await pin(p2), null);
r = await sync(M.token, [cambia(undefined), cambia('')]); assert.ok(r.results.every(x => x.ok)); assert.equal(await pin(p1), '0482');
r = await sync(M.token, [cambia('9001'), cambia('9001', p2)]); assert.ok(r.results.every(x => x.ok)); assert.deepEqual([await pin(p1), await pin(p2)], ['9001', '9001']);
ok('PIN de 4 números; solo el gerente lo cambia; una app anterior no lo borra');

const lista = async () => Object.fromEntries((await rpc('app_list_users', { p_token: M.token })).map(x => [x.username, x]));
assert.deepEqual([(await lista()).oper.online, (await lista()).oper.seen_ago], [false, null]);
const O2 = await rpc('app_login', { p_username: 'oper', p_password: 'nueva-oper' });
const estar = (t, si) => rpc('app_presence', { p_token: t, p_online: si });
await estar(O.token, true); await estar(O2.token, true);
let q = await lista(); assert.equal(q.oper.online, true); assert.equal(q.master.online, false); assert.ok(q.oper.seen_ago <= 2);
await estar(O.token, false); assert.equal((await lista()).oper.online, true);
await db.exec("update app_sessions set online_at = online_at - interval '91 seconds'"); assert.equal((await lista()).oper.online, false);
await estar(O2.token, true); await estar(O2.token, false); assert.equal((await lista()).oper.online, false);
await falla(estar(id(), true), /SESION_INVALIDA/); await falla(rpc('app_list_users', { p_token: O.token }), /gerente/);
ok('conectados: por teléfono, al salir y por tiempo; solo los ve el gerente');

const tarjetas = (n, t = M) => rpc('app_create_cards', { p_token: t.token, p_count: n }), lista2 = () => rpc('app_list_cards', { p_token: M.token });
const marca = (p_codes, p_printed, t = M) => rpc('app_mark_cards', { p_token: t.token, p_codes, p_printed });
for (const x of [tarjetas(1, O), rpc('app_list_cards', { p_token: O.token }), marca([], true, O)]) await falla(x, /gerente/);
for (const n of [0, 501, null]) await falla(tarjetas(n), /1 a 500/); await falla(rpc('app_issued_json'), /permission denied/);
assert.deepEqual(await lista2(), []);
const t1 = await tarjetas(3); assert.deepEqual(t1.map(x => x.slice(0, 10)), ['RC-000101-', 'RC-000102-', 'RC-000103-']); assert.ok(t1.every(x => /^RC-\d{6}-[2-9A-HJKMNP-Z]{4}$/.test(x)));
const [t2, t3] = await Promise.all([tarjetas(500), tarjetas(2)]); assert.equal(new Set([...t1, ...t2, ...t3].map(x => x.slice(3, 9))).size, 505); assert.ok(new Set(t2.map(x => x.slice(10))).size > 490);
// Un numero asignado fuera de la app no se repite; los de prueba no cuentan.
const g = id(); r = await sync(M.token, [op('client_create', { id: g, first_name: 'Gil', last_name: 'Mar' }), op('card_assign', { code: 'RC-000700-ABCD', client_id: b }), op('card_assign', { code: 'RC-999001-EM6T', client_id: g }), op('card_assign', { code: t1[0], client_id: g }), op('card_assign', { code: t1[1], client_id: g })]);
assert.ok(r.results.every(x => x.ok), JSON.stringify(r.results)); assert.equal((await tarjetas(1))[0].slice(0, 9), 'RC-000701');
let ls = await marca([t1[0], t1[2], 'RC-000000-XXXX'], true); const de = c => ls.find(x => x.code === c);
assert.equal(ls.length, 506); assert.equal(ls[0].code.slice(0, 9), 'RC-000701'); assert.equal(ls.filter(x => x.printed_at).length, 2);
assert.deepEqual([t1[0], t1[1], t1[2]].map(c => [de(c).client, de(c).retired]), [['Gil Mar', true], ['Gil Mar', false], [null, false]]);
const cuando = de(t1[0]).printed_at; ls = await marca([t1[0]], true); assert.equal(de(t1[0]).printed_at, cuando); ls = await marca([t1[0]], false); assert.equal(de(t1[0]).printed_at, null); assert.deepEqual(await lista2(), ls);
ok('tarjetas: solo el gerente, sin repetir número, con marca de impresa');

const u = { p_token: M.token, p_id: O.user.id, p_name: 'Oper', p_username: 'oper', p_role: 'operator', p_password: null };
await rpc('app_save_user', { ...u, p_active: false }); await falla(sync(O.token), /SESION_INVALIDA/);
assert.match((await rpc('app_login', { p_username: 'oper', p_password: 'nueva-oper' })).error, /desactivada/);
await rpc('app_save_user', { ...u, p_active: true });
for (let i = 0; i < 8; i++) assert.match((await rpc('app_login', { p_username: 'oper', p_password: 'mala' })).error, /incorrectos/);
assert.match((await rpc('app_login', { p_username: 'oper', p_password: 'nueva-oper' })).error, /Demasiados/);
ok('desactivar cierra sesiones; 8 fallos bloquean 5 minutos');

await rpc('app_save_user', { p_token: M.token, p_id: null, p_name: 'Otro', p_username: 'otro', p_role: 'master', p_active: true, p_password: 'clave-otro' });
const G = await rpc('app_login', { p_username: 'otro', p_password: 'clave-otro' }); const m = { p_token: G.token, p_id: M.user.id, p_name: 'Master Uno', p_username: 'master', p_role: 'master', p_password: null };
await falla(rpc('app_save_user', { ...m, p_active: false }), /master no se puede desactivar/); await sync(M.token);
assert.deepEqual((({ name, active }) => [name, active])(await rpc('app_save_user', { ...m, p_active: true })), ['Master Uno', true]);
// Otro gerente si se puede desactivar.
assert.equal((await rpc('app_save_user', { ...m, p_token: M.token, p_id: G.user.id, p_name: 'Otro', p_username: 'otro', p_active: false })).active, false);
ok('la cuenta master no se desactiva; otro gerente sí');

// Los numeros no vuelven atras aunque se borren las tarjetas, a mano o al eliminar a su cliente.
const numero = async () => Number((await tarjetas(1))[0].slice(3, 9)), ultimo = await numero();
await db.exec('delete from public.issued_cards; delete from public.cards');
assert.equal(await numero(), ultimo + 1);
const h = id(); r = await sync(M.token, [op('client_create', { id: h, first_name: 'Hugo', last_name: 'Paz' }), op('card_assign', { code: 'RC-000900-ABCD', client_id: h }), op('card_assign', { code: 'RC-999002-ABCD', client_id: h }), op('client_delete', { id: h })]);
assert.ok(r.results.every(x => x.ok), JSON.stringify(r.results)); await db.exec('delete from public.issued_cards');
assert.equal(await numero(), 901); assert.deepEqual((await tarjetas(3)).map(x => Number(x.slice(3, 9))), [902, 903, 904]);
await assert.rejects(db.transaction(async tx => { await tx.exec('set local role anon'); await tx.query("select setval('public.card_number_seq', 1)"); }), /permission denied/);
// Al aplicar la migracion sigue desde la mayor que haya.
const previa = await crearBd({ '013_numeros_de_tarjeta.sql': d => d.exec("insert into public.issued_cards (code, number) values ('RC-000140-ABCD', 140)") });
assert.equal(Number((await previa.db.query('select last_value from public.card_number_seq')).rows[0].last_value), 140);
ok('un número de tarjeta no se repite nunca, aunque se borren tarjetas o clientes');

// Consulta del cliente (Mi Monedero): tarjeta y PIN, sin sesion.
const ver = (p_code, p_pin) => rpc('app_client_view', { p_code, p_pin }), ka = id(), K = 'RC-000950-ABCD', T0 = Date.now() - 9e6;
const deK = (type, cents, at, x = {}) => mov(ka, type, cents, { card_code: K, at, ...x });
r = await sync(M.token, [op('client_create', { id: ka, first_name: 'Karla', last_name: 'Díaz', pin: '4827', at: T0 }), op('card_assign', { code: K, client_id: ka }),
  deK('in', 200000, T0 + 1000, { usd_cents: 250, rate_cents: 80000, note: 'nota interna' }), deK('out', 50050, T0 + 2000)]);
assert.ok(r.results.every(x => x.ok), JSON.stringify(r.results));
const cursor = r.cursor; let v = await ver(' rc-000950-abcd ', '4827');
assert.equal(v.status, 'ok'); assert.deepEqual([v.view.name, v.view.since, v.view.balance], ['Karla Díaz', T0, 149950]);
assert.deepEqual(v.view.movements.map(x => [x.type, x.cents, x.balance, x.usd_cents, x.rate_cents]), [['out', 50050, 149950, null, null], ['in', 200000, 200000, 250, 80000]]);
assert.doesNotMatch(JSON.stringify(v), /"4827"|nota interna|Master|phone/);
// Consultar no cambia nada que los telefonos tengan que descargar.
r = await sync(M.token, [], cursor); assert.deepEqual([r.cursor, r.clients.length, r.cards.length, r.movements.length], [cursor, 0, 0, 0]);
assert.deepEqual([await ver('RC-000951-ABCD', '4827'), await ver(null, null)], [{ status: 'inactive' }, { status: 'inactive' }]);
ok('el cliente ve su saldo con tarjeta y PIN, sin datos internos');

for (const left of [4, 3]) assert.deepEqual(await ver(K, '0000'), { status: 'wrong', left });
assert.equal((await ver(K, '4827')).status, 'ok'); // Acertar pone la cuenta a cero.
const fallos = async () => { for (const left of [4, 3, 2, 1]) assert.deepEqual(await ver(K, left === 2 ? null : '0000'), { status: 'wrong', left }); return ver(K, '0000'); };
const pasa = () => db.query("update public.client_access set locked_until = now() - interval '1 second' where client_id = $1", [ka]);
for (const minutes of [15, 30, 60, 120, 240, 480, 960, 1440, 1440]) { assert.deepEqual(await fallos(), { status: 'locked', minutes }); assert.equal((await ver(K, '4827')).status, 'locked'); await pasa(); }
assert.equal((await ver(K, '4827')).status, 'ok');
// Bloqueada la consulta, los retiros siguen. Un PIN nuevo la desbloquea; cambiar otro dato, no.
const cambiaK = (x) => op('client_update', { id: ka, first_name: 'Karla', last_name: 'Díaz', active: true, ...x });
await fallos(); r = await sync(M.token, [deK('out', 100, Date.now()), cambiaK({ phone: '+5353676370' })]); assert.ok(r.results.every(x => x.ok)); assert.equal((await ver(K, '4827')).status, 'locked');
r = await sync(M.token, [cambiaK({ pin: '9135' })]); assert.ok(r.results[0].ok); assert.deepEqual(await ver(K, '4827'), { status: 'wrong', left: 4 }); assert.equal((await ver(K, '9135')).view.balance, 149850);
ok('la consulta se pausa cada 5 fallos, cada vez más tiempo; los retiros siguen');

// Tarjeta sustituida, cliente desactivado, sin PIN y eliminado.
r = await sync(M.token, [op('card_assign', { code: 'RC-000952-ABCD', client_id: ka })]); assert.ok(r.results[0].ok);
assert.equal((await ver(K, '9135')).status, 'inactive'); assert.equal((await ver('RC-000952-ABCD', '9135')).status, 'ok');
await sync(M.token, [cambiaK({ active: false })]); assert.equal((await ver('RC-000952-ABCD', '9135')).status, 'inactive'); await sync(M.token, [cambiaK()]);
await db.query('update public.clients set pin = null where id = $1', [ka]); assert.deepEqual(await ver('RC-000952-ABCD', ''), { status: 'no_pin' });
await db.query("update public.clients set pin = '9135' where id = $1", [ka]); await ver('RC-000952-ABCD', '0000');
r = await sync(M.token, [op('client_delete', { id: ka })]); assert.ok(r.results[0].ok, JSON.stringify(r.results)); assert.equal((await ver('RC-000952-ABCD', '9135')).status, 'inactive');
assert.equal((await db.query('select 1 from public.client_access where client_id = $1', [ka])).rows.length, 0);
ok('sin consulta para tarjetas anuladas, clientes desactivados, sin PIN o eliminados');
