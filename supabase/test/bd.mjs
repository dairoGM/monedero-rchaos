// Postgres en memoria con el esquema real y una llamada equivalente a /rest/v1/rpc.
import { PGlite } from '@electric-sql/pglite';
import { pgcrypto } from '@electric-sql/pglite/contrib/pgcrypto';
import { readFileSync } from 'node:fs';
export async function crearBd() {
  const db = new PGlite({ extensions: { pgcrypto } });
  await db.exec('create schema extensions; create role anon; create role authenticated; grant usage on schema public to anon, authenticated;');
  await db.exec(readFileSync(new URL('../001_esquema.sql', import.meta.url), 'utf8'));
  const rpc = (fn, args = {}) => db.transaction(async tx => {
    if (!/^app_[a-z_]+$/.test(fn)) throw new Error('funcion no valida');
    await tx.exec('set local role anon');
    const k = Object.keys(args);
    const v = k.map(x => (args[x] !== null && typeof args[x] === 'object' ? JSON.stringify(args[x]) : args[x]));
    const r = await tx.query(`select public.${fn}(${k.map((x, i) => `${x} => $${i + 1}`).join(', ')}) as r`, v);
    return r.rows[0].r;
  });
  return { db, rpc };
}
