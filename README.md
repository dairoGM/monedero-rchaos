# Monedero RCHAO'S

Aplicación Android para un negocio que entrega a sus clientes una tarjeta física con saldo. Se lee la tarjeta con la cámara, se ve el saldo del cliente y se le acredita o descuenta dinero en cada compra. Funciona sin conexión y sincroniza con Supabase cuando vuelve internet.

## Qué hace

- **Leer tarjetas:** QR o código de barras con la cámara, con linterna, o el código escrito a mano. Funciona sin conexión. Suena distinto si la tarjeta ya tiene cliente, si está libre o si el código no es de RCHAO'S.
- **Registrar clientes:** si la tarjeta está libre, se asigna a un cliente nuevo con nombre y apellidos, y teléfono y WhatsApp opcionales. Una tarjeta no puede pertenecer a dos clientes. La app genera un PIN de 4 números para el cliente, que se puede cambiar.
- **Consultar y mover saldo:** si la tarjeta ya tiene cliente, muestra su saldo en CUP y permite asignar o retirar dinero, con recibo.
- **USD a CUP:** las entregas se reciben en USD y se acreditan en CUP con la tasa de cambio de ese momento. Al abrir una tarjeta se descuenta además un porcentaje de apertura.
- **Configuración:** el master define el importe inicial, la tasa de cambio y el porcentaje de apertura que aparecen ya escritos al asignar una tarjeta. La tasa aparece también al asignar saldo; si no hay ninguna configurada, se propone la última usada. Se pueden cambiar en cada asignación.
- **Historial:** asignaciones y retiros de cada cliente, con fecha, autor, filtros y totales.
- **Clientes:** listado con búsqueda, edición, cambio de tarjeta por pérdida o daño, y eliminación.
- **Usuarios:** una cuenta master y operadores. El master crea cuentas, las desactiva y ve quién está conectado o cuándo entró por última vez.
- **Sincronizar:** automático, sin botones. Cada cambio se guarda primero en el teléfono y se envía al momento o cuando vuelve la conexión. La app siempre muestra si hay conexión, lo que está en espera y lo que el servidor rechazó.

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
| Códigos para la imprenta | Node.js con `qrcode` |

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
tarjetas/      generador de códigos QR para la imprenta
```

## Instalar

1. Compila la APK (ver más abajo) y cópiala al teléfono (Android 8 o superior) y ábrela.
2. Permite instalar desde ese origen cuando Android lo pida.
3. Con internet, abre la app y crea la cuenta master. **La primera cuenta que se registra es la master**, así que hazlo antes de repartir la APK.
4. En **Usuarios**, crea las cuentas del resto. Cada persona cambia su contraseña al entrar por primera vez.

La primera entrada en cada teléfono necesita internet. Después se puede entrar y trabajar sin conexión.

## Reglas

- Saldo de una tarjeta nueva: (importe en USD − % de apertura) × tasa. Ejemplo: 50 USD, 5 % y tasa 950 dan 47.50 × 950 = 45,125.00 CUP.
- Las asignaciones posteriores no llevan porcentaje: importe en USD × tasa.
- Los retiros y los saldos van siempre en CUP.
- Los totales de hoy empiezan de cero a medianoche. El master puede reiniciarlos antes en todos los teléfonos; no borra movimientos ni cambia saldos. «Recibido en USD» es lo entregado por los clientes, antes de descontar la apertura.
- Cada tarjeta pertenece a un solo cliente. Una tarjeta sustituida queda anulada y no se puede volver a usar.
- El PIN identifica al cliente: se ve en su ficha y quien atiende puede compararlo. Para asignar saldo hay que escribirlo en la app; sin PIN no se puede asignar, y el master se lo pone a quien no tenga. Los retiros no lo piden. Después de asignar la tarjeta, solo el master lo cambia.
- Al eliminar un cliente, sus tarjetas quedan libres para otro. El saldo se pierde. Sus movimientos se conservan en el servidor, pero no se ven en la app.
- Formato del código: `RC-000148-7K2M`. Se define en `CardCode`, en `app/src/main/kotlin/com/rchaos/monedero/data/Core.kt`.
- Operadores y master asignan y retiran saldo y registran clientes. Solo el master edita clientes, cambia tarjetas y gestiona usuarios.
- Con conexión, el servidor autoriza cada retiro. Si dos teléfonos intentan gastar el mismo saldo a la vez, solo pasa uno y el otro recibe el aviso.
- Sin conexión se usa el último saldo conocido. Si dos teléfonos cobran así el mismo saldo, queda negativo y la app lo avisa.
- Un movimiento no se edita ni se borra: se corrige con otro movimiento.

## Compilar

1. Instala JDK 17 o superior y el SDK de Android, con su ruta en `local.properties`.
2. Copia `supabase.properties.example` como `supabase.properties` y pon la dirección y la clave pública de tu proyecto de Supabase.
3. Compila:

```
./gradlew assembleRelease
```

La APK queda en `app/build/outputs/apk/release/`. Para una versión nueva, sube `versionCode` y `versionName` en `app/build.gradle.kts`.

### Clave de firma

`keystore/` contiene la clave con la que se firma la APK y su contraseña. No está en git. **Guarda una copia en lugar seguro**: sin ella no se pueden publicar actualizaciones que se instalen encima de la app actual.

## Servidor

Los archivos `supabase/*.sql` se aplican en orden sobre una base vacía. Crea la cuenta master en cuanto lo apliques: hasta entonces, quien conozca la dirección y la clave pública puede registrarla. La app solo lleva la clave pública. Las tablas están cerradas y todo pasa por las funciones `app_*`, que comprueban la sesión y el rol.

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

```
cd tarjetas && npm install
node generar.mjs 101 100     # 100 tarjetas a partir de la 000101
```

Crea una carpeta con `codigos.csv` y un QR en SVG por tarjeta. Imprime el QR oscuro sobre fondo blanco, con su margen, de 2 cm de lado como mínimo. Prueba una tarjeta impresa antes de encargar el lote.
