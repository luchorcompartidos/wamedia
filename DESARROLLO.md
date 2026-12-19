# DESARROLLO — WAMedia

> Se carga solo en cada chat (lo importa `CLAUDE.md`). Por eso: **corto**. Solo lo vigente.
> Lo terminado y el historial van a `CHANGELOG.md`. Lecciones para otras apps: `plantilla/GUIA-TECNICA.md` del repo home.

---

## 1. Ficha rápida
| Campo | Valor |
|---|---|
| App | WAMedia (inspector de WhatsApp Media) |
| Repo | luchorcompartidos/wamedia |
| URL publicada | — (APK: https://github.com/luchorcompartidos/wamedia/releases/latest/download/wamedia.apk) |
| Tipo | Android APK (Kotlin nativo, sin librerías, pantallas armadas con código) + módulo reutilizable `wamedia-core` |
| Estado | Prototipo |
| Última versión (Release) | v0.0.4 — 2026-12-19 |
| Se conecta con | ninguno (solo GitHub para buscar e instalar la versión nueva) |
| Dispositivos viejos (Android 5/6) | No (la app pide Android 11+; el módulo compila con minSdk 21 para reutilizarlo) |
| Guías del repo home que aplican | ESTANDAR-VERSIONES.md (sección APK nativo) |

## 2. Etapa actual
**Etapa 1 — Versión inicial (alternativa A: escaneo + huellas, sin saber el chat)**
- Objetivo: ver los archivos más pesados y los repetidos de WhatsApp Media y sacarlos a «Revisar» o borrarlos.
- En curso: pruebas en el celular.

## 3. Pendientes (en orden: el primero es la próxima tarea)
1. Probar v0.0.4 en el Moto g84 — listo cuando: instala, pide «Acceso a todos los archivos», escanea (con y sin WhatsApp Business), el resumen por tipo da números razonables comparados con WhatsApp → Almacenamiento; «Más pesados» filtra, muestra miniaturas, abre con otra app, marca y mueve a Revisar; «Repetidos» muestra copias (ej. una foto reenviada, o enviada y recibida) y «Dejar una sola copia» las mueve; en «Carpeta Revisar» restaurar devuelve el archivo a WhatsApp (se ve otra vez en el chat) y vaciar libera el espacio; «Ubicación» (en Repetidos y en Carpeta Revisar) y el menú de mantener apretado en «Más pesados» (Marcar/Abrir/Abrir ubicación...) abren la carpeta del archivo en la app Archivos. Anotar cuánto tarda el primer escaneo con duplicados y el segundo (caché). Actualizador (v0.0.4): «Buscar versión nueva» (abajo en la pantalla principal) responde; cuando salga la próxima versión, al abrir o volver a WAMedia (o a los 30 min con la app a la vista) aparece «Versión … disponible» → «Descargar e instalar» baja dentro de la app y abre el instalador (la primera vez pide «Permitir de esta fuente»; al volver se ofrece de nuevo). Ojo: mientras falten los Secrets de firma, instalar encima puede fallar y pedir desinstalar.
2. Proveedor de chats por exportación (alternativa B): recibir por «Compartir» el .zip/.txt de «Exportar chat», leer adjuntos y fechas, cruzar por nombre y huella, y mostrar «aparece en: chat X, chat Y» en «Más pesados» y «Repetidos».
3. Más adelante, si hace falta: proveedor por accesibilidad (alternativa C) para quitar un archivo de un solo chat; integrar `wamedia-core` en DiskCompare / DiskAlert.
- Dudas abiertas: firma fija (faltan los Secrets `KEYSTORE_B64` y `KEYSTORE_PASS` en este repo; sin ellos el APK se firma con una clave temporal y cada versión pide desinstalar la anterior).

## 4. Decisiones vigentes
- 2026-12-19 Actualizador dentro de la app (`Actualizador.kt`, estándar «APK nativo» como Recordatorios; mismo archivo que DiskAlert): consulta GitHub (API `releases/latest`, si falla la redirección) al abrir y al volver (`Pantalla.onResume`, mínimo 10 min) y cada 30 min con la app a la vista; si hay versión más alta, diálogo una vez por versión en cada apertura. Descarga con DownloadManager (asset fijo `wamedia.apk`), abre el instalador; sin la app a la vista, notificación; si falla, navegador. Permisos `INTERNET` y `REQUEST_INSTALL_PACKAGES`, receptor `DescargaReceiver`. Sin revisión en segundo plano.
- 2026-12-18 Estructura: app aparte + módulo `wamedia-core` (Android library) reutilizable por otras apps; sin pantallas en el módulo. Punto de extensión `ProveedorDeChats` para sumar después la relación archivo → chats (B: exportaciones, C: accesibilidad).
- 2026-12-18 Kotlin nativo sin librerías (como DiskAlert); caché de huellas con el SQLite de Android (`wamedia_huellas.db`), no Room. App minSdk 30 (no hace falta tablets viejas); módulo minSdk 21.
- 2026-12-18 Duplicados = mismo contenido: tamaño → SHA-256 parcial (tamaño + primeros y últimos 64 KB) → SHA-256 completo. Copia sugerida para conservar: la recibida (no «Sent»), no privada, más vieja.
- 2026-12-18 Acción por defecto «Mover a Revisar» (`/sdcard/WAMedia-Revisar`, misma estructura de carpetas, con `.nomedia`, registro en `revisar.json`), restaurable; «Borrar» directo pide confirmación. Mover o borrar quita el archivo de todos los chats donde aparece (los mensajes quedan sin el archivo); quitarlo de un solo chat solo se puede dentro de WhatsApp.
- 2026-12-18 «Abrir ubicación» (`abrirUbicacion` en `Ui.kt`): abre la carpeta del archivo en la app Archivos de Android (URI de `com.android.externalstorage.documents`, tipo carpeta; si no, `resource/folder`; si no, muestra la ruta). Android no permite pedir que el explorador marque el archivo: se avisa el nombre y se copia al portapapeles para buscarlo. Está al lado de cada «Abrir» (Repetidos y Carpeta Revisar) y en «Más pesados» en el menú de mantener apretado (Marcar/Desmarcar, Abrir, Abrir ubicación...); ahí marcar queda en la casilla y en ese menú.
- 2026-12-18 Perfiles: WhatsApp (`Android/media/com.whatsapp/WhatsApp/Media` y la vieja `WhatsApp/Media`) y WhatsApp Business (opcional, marcado por defecto). Tamaño mínimo por defecto 100 KB.

## 5. Datos técnicos de esta app
- Módulo `wamedia-core` (`com.luchor.wamedia.core`): `Modelo.kt` (Tipo, Perfil, ArchivoMedia, GrupoDuplicado, Resultado, ProveedorDeChats), `Escaner.kt`, `Huellas.kt` (huellas + `CacheHuellas`), `Duplicados.kt` (agrupar + `Inspector`, punto de entrada), `Revisar.kt` (carpeta Revisar + `Borrado`).
- App (`com.luchor.wamedia`): `Ui.kt` (formatos, `Estado`, `Ajustes`, `Permisos`, `Miniaturas`, `Pantalla` base con `aplicar`), `MainActivity.kt`, `ListaActivity.kt` (Más pesados), `DuplicadosActivity.kt` (Repetidos), `RevisarActivity.kt`, `Actualizador.kt` (versión nueva: aviso, descarga e instalación).
- El último escaneo vive en memoria (`Estado.resultado`): al cerrar la app hay que escanear de nuevo (las huellas quedan en caché, así que es rápido).
- Cómo se publica: push a main → `compilar.yml` compila, revisa con lint (app contra Android 11, módulo contra Android 5.0) y publica la Release según la marca del commit (`wamedia-X.Y.Z.apk` y `wamedia.apk`). Un push solo de `.md` no compila.
- Cómo se prueba: en el celular. En el entorno de Claude no hay SDK de Android: se compila en GitHub Actions.
- Releases: según `ESTANDAR-VERSIONES.md` del repo home (`[major]` / `[minor]` / `[patch]` / `[skip release]` en el commit).
