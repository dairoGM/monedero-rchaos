// Genera codigos unicos para la imprenta: node generar.mjs <primer numero> <cantidad>
// Crea lote-<desde>-<hasta>/codigos.csv y un QR vectorial (SVG) por tarjeta.
import { randomInt } from 'node:crypto';
import { existsSync, mkdirSync, writeFileSync } from 'node:fs';
import QRCode from 'qrcode';
const [desde, cuantas] = process.argv.slice(2).map(Number);
if (!(desde > 0) || !(cuantas > 0) || desde + cuantas > 1e6) { console.error('Uso: node generar.mjs <primer numero> <cantidad>'); process.exit(1); }
const n = x => String(x).padStart(6, '0');
const dir = new URL(`./lote-${n(desde)}-${n(desde + cuantas - 1)}/`, import.meta.url);
if (existsSync(dir)) { console.error('Ese lote ya existe: no se sobrescribe, sus tarjetas pueden estar impresas.'); process.exit(1); }
mkdirSync(new URL('qr/', dir), { recursive: true });
const ABC = '23456789ABCDEFGHJKMNPQRSTUVWXYZ'; // sin 0/O ni 1/I/L
const filas = ['codigo,archivo_qr'];
for (let i = desde; i < desde + cuantas; i++) {
  const codigo = `RC-${n(i)}-${Array.from({ length: 4 }, () => ABC[randomInt(ABC.length)]).join('')}`;
  writeFileSync(new URL(`qr/${codigo}.svg`, dir), await QRCode.toString(codigo, { type: 'svg', errorCorrectionLevel: 'M', margin: 2 }));
  filas.push(`${codigo},qr/${codigo}.svg`);
}
writeFileSync(new URL('codigos.csv', dir), filas.join('\r\n') + '\r\n');
console.log(`${cuantas} tarjetas en ${dir.pathname}`);
