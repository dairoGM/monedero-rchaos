// Imita el endpoint RPC de Supabase para las pruebas de la app. POST /__reset vacia la base; /__cortar activa o quita la caida de red;
// /__vaciar borra los movimientos a mano, como desde un editor de la base, sin avisar a los telefonos.
import http from 'node:http';
import { crearBd } from './bd.mjs';
let bd = await crearBd(), cortar = false;
http.createServer(async (q, s) => {
  let t = ''; for await (const c of q) t += c;
  const enviar = (c, o) => { s.writeHead(c, { 'content-type': 'application/json' }); s.end(JSON.stringify(o)); };
  try {
    if (q.url === '/__reset') { bd = await crearBd(); return enviar(200, {}); }
    if (q.url === '/__cortar') { cortar = !cortar; return enviar(200, {}); }
    if (q.url === '/__vaciar') { await bd.db.exec("delete from public.movements"); return enviar(200, {}); }
    const r = await bd.rpc(q.url.replace('/rest/v1/rpc/', ''), t ? JSON.parse(t) : {});
    // Simula que la red se cae despues de aplicar los cambios y antes de responder.
    if (cortar) return s.destroy();
    enviar(200, r);
  } catch (e) { enviar(e.code === '28000' ? 403 : 400, { message: e.message, code: e.code }); }
}).listen(Number(process.env.PORT ?? 54999), '127.0.0.1', () => console.log('listo'));
