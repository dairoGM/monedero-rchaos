# Monedero RCHAO'S

Aplicación Android para un negocio que entrega a sus clientes una tarjeta física con saldo. Se lee la tarjeta con la cámara, se ve el saldo del cliente y se le acredita o descuenta dinero en cada compra. Funciona sin conexión y sincroniza con Supabase cuando vuelve internet.

## Qué hace

- **Leer tarjetas:** QR o código de barras con la cámara, con linterna, o el código escrito a mano. Funciona sin conexión. Suena distinto si la tarjeta ya tiene cliente, si está libre o si el código no es de RCHAO'S.
- **Registrar clientes:** si la tarjeta está libre, se asigna a un cliente nuevo con nombre y apellidos, y teléfono y WhatsApp opcionales. Una tarjeta no puede pertenecer a dos clientes. La app genera un PIN de 4 números para el cliente, que se puede cambiar.
- **Consultar y mover saldo:** si la tarjeta ya tiene cliente, muestra su saldo en CUP y permite asignar o retirar dinero, con recibo.
- **USD a CUP:** las entregas se reciben en USD y se acreditan en CUP con la tasa de cambio de ese momento. Al abrir una tarjeta se descuenta además un porcentaje de apertura.
- **Configuración:** el gerente define el importe inicial, la tasa de cambio y el porcentaje de apertura que aparecen ya escritos al asignar una tarjeta. La tasa aparece también al asignar saldo; si no hay ninguna configurada, se propone la última usada. Se pueden cambiar en cada asignación.
- **Asignar y retirar en dos pasos:** quien atiende escribe el importe y toca «Siguiente». La pantalla siguiente se le muestra al cliente, que ve cuánto se le va a asignar o retirar y escribe su PIN en el mismo teléfono. Con el PIN correcto la operación se hace sola, sin tocar ningún botón.
- **Tarjetas:** el gerente genera de 1 a 500 tarjetas a la vez, las ve por las dos caras, las exporta para la imprenta y marca las que ya se imprimieron.
- **Historial:** asignaciones y retiros de cada cliente, con fecha, autor, filtros y totales.
- **Clientes:** listado con búsqueda, edición, cambio de tarjeta por pérdida o daño, y eliminación.
- **Usuarios:** gerentes y vendedores. El gerente crea cuentas, las desactiva y ve quién está conectado o cuándo entró por última vez.
- **Sincronizar:** automático, sin botones. Cada cambio se guarda primero en el teléfono y se envía al momento o cuando vuelve la conexión. En Inicio se ve si hay conexión y la fecha y hora de la última vez que la hubo, que con conexión es la hora actual; al tocar ese estado aparece lo que está en espera y lo que el servidor rechazó.
- **App para clientes:** desde el menú de Inicio, el gerente y el vendedor comparten la app con la que cada cliente consulta su saldo ([monedero-rchaos-cliente](https://github.com/dairoGM/monedero-rchaos-cliente)). Para Android se envía el archivo; para iPhone, el enlace. Ahí se ve también la versión de las dos apps.

## Tecnología

| Parte | Tecnología |
| --- | --- |
| Lenguaje e interfaz | Kotlin 1.9, Jetpack Compose, Material 3, Navigation Compose |
| Cámara y códigos | CameraX y ML Kit, con el modelo incluido en la app |
| Datos en el teléfono | Room (SQLite) y EncryptedSharedPreferences para la sesión |
| Sincronización | WorkManager, Retrofit y Gson |
| Inyección de dependencias | Hilt |
| Servidor | Supabase: PostgreSQL con RLS y funciones en PL/pgSQL |
| Pruebas | Robolectric, Compose UI Test, Roborazzi y PGlite (PostgreSQL en memoria, con Node) |
| Tarjetas para la imprenta | ZXing para el QR, exportadas en PNG desde la app |

Android 8 (API 26) o superior, en `arm64-v8a` y `armeabi-v7a`.

### Cómo funciona la sincronización

- Cada movimiento lleva un identificador único creado en el teléfono. Si se corta la conexión y se reenvía, el servidor no lo aplica dos veces.
- El servidor vuelve a comprobar los permisos, la tarjeta y el importe de cada operación.
- El dinero se guarda en centavos, como número entero, para que no haya errores de redondeo. El servidor repite la conversión de USD a CUP y rechaza lo que no coincida.

### Estructura

```
app/src/main/kotlin/com/rchaos/monedero/
  data/        reglas, base local, sesión, API y sincronización
  ui/          tema, componentes, navegación y pantallas
app/src/test/  pruebas de sincronización, recorrido y capturas
supabase/      esquema SQL y sus pruebas
tarjetas/      generador anterior de códigos QR, con el que se hizo el primer lote
```

## Instalar

1. Compila la APK (ver más abajo) y cópiala al teléfono (Android 8 o superior) y ábrela.
2. Permite instalar desde ese origen cuando Android lo pida.
3. Con internet, abre la app y crea la cuenta del gerente. **La primera cuenta que se registra es la del gerente**, así que hazlo antes de repartir la APK.
4. En **Usuarios**, crea las cuentas del resto. Cada persona cambia su contraseña al entrar por primera vez.

La primera entrada en cada teléfono necesita internet. Después se puede entrar y trabajar sin conexión.

## Reglas

- Saldo de una tarjeta nueva: (importe en USD − % de apertura) × tasa. Ejemplo: 50 USD, 5 % y tasa 950 dan 47.50 × 950 = 45,125.00 CUP.
- Las asignaciones posteriores no llevan porcentaje: importe en USD × tasa.
- Los retiros y los saldos van siempre en CUP.
- Los totales de hoy empiezan de cero a medianoche. El gerente puede reiniciarlos antes en todos los teléfonos; no borra movimientos ni cambia saldos. «Recibido en USD» es lo entregado por los clientes, antes de descontar la apertura.
- Cada tarjeta pertenece a un solo cliente. Una tarjeta sustituida queda anulada y no se puede volver a usar.
- El PIN identifica al cliente. Solo el gerente lo ve en su ficha; el vendedor no, porque lo escribe el cliente. Para asignar o retirar saldo hay que escribirlo en la app; sin PIN no se puede hacer ninguna de las dos cosas, y el gerente se lo pone a quien no tenga. Después de asignar la tarjeta, solo el gerente lo cambia.
- Al eliminar un cliente se borran para siempre sus datos, sus tarjetas y todos sus movimientos, en los teléfonos y en el servidor. El saldo se pierde, lo suyo deja de contar en los totales y sus tarjetas quedan libres para otro. En el servidor solo queda su identificador interno, sin ningún dato, para que los demás teléfonos también lo borren.
- Formato del código: `RC-000148-7K2M`. Se define en `CardCode`, en `app/src/main/kotlin/com/rchaos/monedero/data/Core.kt`.
- El vendedor lee tarjetas, consulta clientes y retira saldo; ve solo los retiros. Todo lo demás es del gerente: registrar, editar y eliminar clientes, asignar saldo, tarjetas, usuarios y configuración. El servidor comprueba lo mismo.
- La cuenta con usuario `master` no se puede desactivar. Las de otros gerentes, sí.
- En la base de datos los roles se llaman `master` (gerente) y `operator` (vendedor).
- Con conexión, el servidor autoriza cada retiro. Si dos teléfonos intentan gastar el mismo saldo a la vez, solo pasa uno y el otro recibe el aviso.
- Si el servidor rechaza un retiro por falta de saldo, el teléfono muestra el saldo del servidor, vuelve a descargar los movimientos y quita los que allí ya no existen.
- No borres filas a mano en la base de datos: los teléfonos no se enteran y siguen mostrando el saldo anterior hasta que se les rechaza un retiro. Los clientes se eliminan desde la app.
- Sin conexión se usa el último saldo conocido. Si dos teléfonos cobran así el mismo saldo, queda negativo y la app lo avisa.
- Un movimiento no se edita ni se borra suelto: se corrige con otro movimiento. Solo desaparece al eliminar a su cliente.

## Compilar

1. Instala JDK 17 o superior y el SDK de Android, con su ruta en `local.properties`.
2. Copia `supabase.properties.example` como `supabase.properties` y pon la dirección y la clave pública de tu proyecto de Supabase.
3. Pon al lado de esta carpeta el proyecto de la app de clientes, en `Monedero-RChaos-Cliente`, y crea su APK con `npm run apk -- --real`. Va dentro de esta para poder compartirla.
4. Compila:

```
./gradlew assembleRelease
```

La APK queda en `app/build/outputs/apk/release/`. Para una versión nueva, sube `versionCode` y `versionName` en `app/build.gradle.kts`. Si cambia la app de clientes, vuelve a compilar esta: si no, se sigue compartiendo la versión anterior.

### Clave de firma

`keystore/` contiene la clave con la que se firma la APK y su contraseña. No está en git. **Guarda una copia en lugar seguro**: sin ella no se pueden publicar actualizaciones que se instalen encima de la app actual.

## Servidor

Los archivos `supabase/*.sql` se aplican en orden sobre una base vacía. Crea la cuenta del gerente en cuanto lo apliques: hasta entonces, quien conozca la dirección y la clave pública puede registrarla. La app solo lleva la clave pública. Las tablas están cerradas y todo pasa por las funciones `app_*`, que comprueban la sesión y el rol.

Antes de aplicar `010_gerente_vendedor_y_tarjetas.sql` en una base en uso, comprueba que todos los teléfonos hayan sincronizado: desde ese momento el servidor rechaza las altas y las asignaciones de saldo que un vendedor tuviera en espera.

`011_borrar_cliente.sql` borra también, para siempre, a los clientes eliminados con versiones anteriores, que hasta entonces se conservaban ocultos con sus movimientos. Saca antes una copia si necesitas ese historial.

Nunca pongas la contraseña de la base de datos en este repositorio ni en la app.

## Pruebas

```
cd supabase/test && npm install
npm test                              # reglas del servidor
PORT=54998 node servidor.mjs          # servidor de prueba, déjalo abierto
PORT=54997 node servidor.mjs          # otro igual, en otra terminal
```

En otra terminal:

```
MONEDERO_URL=http://127.0.0.1:54998/ MONEDERO_URL_2=http://127.0.0.1:54997/ ./gradlew testDebugUnitTest
```

Las imágenes de cada pantalla quedan en `capturas/`.

## Tarjetas para la imprenta

En la app, como gerente: **Tarjetas → Generar**, en la barra inferior. Las nuevas quedan seleccionadas; «Exportar» guarda en la galería, en `Tarjetas RCHAOS`, una imagen PNG por tarjeta con el anverso arriba y el reverso debajo. Cada cara mide 83.729 × 53.915 mm: 2160 × 1391 píxeles, unos 655 ppp. Entre las dos hay una franja blanca de 80 píxeles, unos 3.1 mm.

- La numeración empieza en la 000101: de la 000001 a la 000100 son el primer lote, hecho con `tarjetas/generar.mjs`. No aparecen en la lista de la app, pero funcionan igual.
- Un número de tarjeta no se repite nunca, aunque se borren tarjetas o clientes: el servidor lleva la cuenta aparte.
- No uses `generar.mjs` para lotes nuevos: la app no conoce esos códigos y podría repetir el número.
- El arte original es algo más alto que esa medida: la app recorta unos 0.9 mm de fondo por arriba y por abajo, sin deformarlo.
- Imprime al 100 %, sin ajustar a la página. Las medidas van anotadas en el PNG: si se envía por WhatsApp como foto, se pierden; envíalo como documento.
- Prueba una tarjeta impresa antes de encargar el lote.
