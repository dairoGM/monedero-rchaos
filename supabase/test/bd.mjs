// Postgres en memoria con el esquema real y una llamada equivalente a /rest/v1/rpc.
import { PGlite } from '@electric-sql/pglite';
import { pgcrypto } from '@electric-sql/pglite/contrib/pgcrypto';
import { readFileSync } from 'node:fs';
/** [antes]: por archivo, lo que se ejecuta justo antes de aplicarlo, para probar una migracion con datos. */
export async function crearBd(antes = {}) {
  const db = new PGlite({ extensions: { pgcrypto } });
  await db.exec('create schema extensions; create role anon; create role authenticated; grant usage on schema public to anon, authenticated;');
  for (const f of ['001_esquema.sql', '002_contacto_y_retiro_seguro.sql', '003_usuarios_conectados.sql', '004_tasa_de_cambio.sql', '005_eliminar_cliente.sql', '006_tasa_configurable.sql', '007_pin_del_cliente.sql', '008_guardar_configuracion.sql', '009_reiniciar_totales.sql', '010_gerente_vendedor_y_tarjetas.sql', '011_borrar_cliente.sql', '012_proteger_master.sql', '013_numeros_de_tarjeta.sql', '014_consulta_del_cliente.sql']) {
    if (antes[f]) await antes[f](db);
    await db.exec(readFileSync(new URL('../' + f, import.meta.url), 'utf8'));
  }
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
