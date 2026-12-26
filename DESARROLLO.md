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
| Última versión (Release) | v0.0.5 — 2026-12-25 |
| Se conecta con | ninguno (solo GitHub para buscar e instalar la versión nueva). Lee la copia local de WhatsApp en el teléfono |
| Dispositivos viejos (Android 5/6) | No (la app pide Android 11+; el módulo compila con minSdk 21 para reutilizarlo) |
| Guías del repo home que aplican | ESTANDAR-VERSIONES.md (sección APK nativo) |

## 2. Etapa actual
**Etapa 2 — Archivos por chat (leyendo la copia de WhatsApp con la clave de 64 dígitos)**
- Objetivo: buscar un contacto o grupo y ver, abrir o sacar los archivos de esa conversación.
- En curso: pruebas en el celular (en un emulador con Android 15 y datos inventados anda todo).

## 3. Pendientes (en orden: el primero es la próxima tarea)
1. Probar v0.0.5 en el Moto g84 — listo cuando:
   - Antes: v0.0.6 con firma fija (ver dudas abiertas). Para pasar a ella hay que desinstalar **una última vez** (antes, restaurar o vaciar «Carpeta Revisar»).
   - «Por chat» sin copia con clave muestra los pasos; con la copia activada en WhatsApp pide la clave, la acepta y arma la lista; los contactos salen con nombre; buscar encuentra el chat; los archivos de un chat conocido coinciden con los de WhatsApp (Info del chat → Archivos) y se abren (foto, video, nota de voz, documento).
   - «Más pesados» y «Repetidos» muestran «En: …». Anotar cuánto tarda la primera lectura y cuántos quedan en «Sin chat identificado».
   - En DiskAlert, cambiar el nombre de la copia vigilada a `msgstore.db.crypt15`.
   - De v0.0.4 (sin respuesta todavía): resumen por tipo parecido al de WhatsApp → Almacenamiento; mover a Revisar, restaurar y vaciar; «Ubicación»; «Buscar versión nueva» y «Descargar e instalar».
2. Solo si leer la copia no alcanza: exportación de chats (alternativa B), recibir por «Compartir» el .zip/.txt de «Exportar chat» y cruzar por nombre y huella.
3. Más adelante, si hace falta: accesibilidad (alternativa C) para quitar un archivo de un solo chat; integrar `wamedia-core` en DiskCompare / DiskAlert.
- Dudas abiertas: firma fija. El usuario tiene que cargar los Secrets `KEYSTORE_PASS` y `KEYSTORE_B64` (archivo `wamedia-secretos-github.txt`, entregado en el chat del 2026-12-26). Después: publicar v0.0.6 `[patch]` y comprobar que el certificado del APK tenga la huella `HUELLA` de `compilar.yml`.

## 4. Decisiones vigentes
- 2026-12-26 Firma: el error de paquete al instalar era por la firma (v0.0.1 a v0.0.5 salieron cada una con una clave temporal distinta). Clave fija propia de WAMedia en los Secrets del repo; `compilar.yml` controla su huella y **no publica una Release sin ella**. La clave nunca va al repo.
- 2026-12-25 «Por chat»: el chat de cada archivo sale de la copia local de WhatsApp **cifrada de extremo a extremo con clave de 64 dígitos** (`Databases/msgstore.db.crypt15`), que se lee sin root. La `.crypt14` no se puede (la clave la tiene solo WhatsApp); con contraseña o llave de acceso tampoco (no muestran la clave). Se lee la copia completa más nueva; los `msgstore-increment-*` no (otro formato), así que lo último aparece después de la próxima copia. Se vuelve a leer solo si cambia la fecha de la copia.
- 2026-12-25 Privacidad: la clave se guarda cifrada con el Keystore de Android; la base descifrada se borra apenas se lee; queda solo la lista de chats y archivos (`wamedia_chats.db`), nunca el texto de los mensajes. Clave y lista quedan fuera de la copia de Android (`res/xml/respaldo*.xml`). La pantalla de la clave no permite capturas. «Olvidar la clave y los chats» borra todo.
- 2026-12-25 Nombres: los grupos y canales vienen en la copia; los contactos no (WhatsApp los saca de `wa.db`), se cruzan por número con la agenda (`READ_CONTACTS`, opcional; sin permiso se ve el número). Orden: «Más recientes» primero; «Estados» y «Sin chat identificado» siempre al final.
- 2026-12-25 «Por chat» muestra todos los tamaños (no usa el mínimo del escaneo) y no necesita escanear antes. Si Android no da dirección para abrir un archivo oculto, lo presta `ArchivoProvider` (solo lectura).
- 2026-12-19 Actualizador dentro de la app (`Actualizador.kt`, estándar «APK nativo» como Recordatorios; mismo archivo que DiskAlert): consulta GitHub (API `releases/latest`, si falla la redirección) al abrir y al volver (`Pantalla.onResume`, mínimo 10 min) y cada 30 min con la app a la vista; si hay versión más alta, diálogo una vez por versión en cada apertura. Descarga con DownloadManager (asset fijo `wamedia.apk`), abre el instalador; sin la app a la vista, notificación; si falla, navegador. Permisos `INTERNET` y `REQUEST_INSTALL_PACKAGES`, receptor `DescargaReceiver`. Sin revisión en segundo plano.
- 2026-12-18 Estructura: app aparte + módulo `wamedia-core` (Android library) reutilizable por otras apps; sin pantallas en el módulo. Punto de extensión `ProveedorDeChats` para la relación archivo → chats: hoy lo cumple `IndiceChats` (copia con clave); quedan posibles B (exportaciones) y C (accesibilidad).
- 2026-12-18 Kotlin nativo sin librerías (como DiskAlert); caché de huellas con el SQLite de Android (`wamedia_huellas.db`), no Room. App minSdk 30 (no hace falta tablets viejas); módulo minSdk 21.
- 2026-12-18 Duplicados = mismo contenido: tamaño → SHA-256 parcial (tamaño + primeros y últimos 64 KB) → SHA-256 completo. Copia sugerida para conservar: la recibida (no «Sent»), no privada, más vieja.
- 2026-12-18 Acción por defecto «Mover a Revisar» (`/sdcard/WAMedia-Revisar`, misma estructura de carpetas, con `.nomedia`, registro en `revisar.json`), restaurable; «Borrar» directo pide confirmación. Mover o borrar quita el archivo de todos los chats donde aparece (los mensajes quedan sin el archivo); quitarlo de un solo chat solo se puede dentro de WhatsApp.
- 2026-12-18 «Abrir ubicación» (`abrirUbicacion` en `Ui.kt`): abre la carpeta del archivo en la app Archivos de Android (URI de `com.android.externalstorage.documents`, tipo carpeta; si no, `resource/folder`; si no, muestra la ruta). Android no permite pedir que el explorador marque el archivo: se avisa el nombre y se copia al portapapeles para buscarlo. Está al lado de cada «Abrir» (Repetidos y Carpeta Revisar) y en «Más pesados» en el menú de mantener apretado (Marcar/Desmarcar, Abrir, Abrir ubicación...); ahí marcar queda en la casilla y en ese menú.
- 2026-12-18 Perfiles: WhatsApp (`Android/media/com.whatsapp/WhatsApp/Media` y la vieja `WhatsApp/Media`) y WhatsApp Business (opcional, marcado por defecto). Tamaño mínimo por defecto 100 KB.

## 5. Datos técnicos de esta app
- Módulo `wamedia-core` (`com.luchor.wamedia.core`): `Modelo.kt` (Tipo, Perfil, ArchivoMedia, GrupoDuplicado, Resultado, ProveedorDeChats), `Escaner.kt`, `Huellas.kt` (huellas + `CacheHuellas`), `Duplicados.kt` (agrupar + `Inspector`, punto de entrada), `Revisar.kt` (carpeta Revisar + `Borrado`), `Cripto15.kt` (`Clave64`, descifrar `.crypt15` por partes), `Chats.kt` (`CopiasLocales`, `LectorDeChats`, `BaseChats`, `PorChat`).
- App (`com.luchor.wamedia`): `Ui.kt` (formatos, `Estado`, `Ajustes`, `Permisos`, `Miniaturas`, `Pantalla` base con `aplicar`), `MainActivity.kt`, `ListaActivity.kt` (Más pesados, y los archivos de un chat con los extras `CHAT` y `PERFIL`), `ChatsActivity.kt` (Por chat: ayuda, clave, lectura y lista), `Chats.kt` (`ClaveGuardada`, `Contactos`, `TrabajoChats`, nombres), `ArchivoProvider.kt`, `DuplicadosActivity.kt` (Repetidos), `RevisarActivity.kt`, `Actualizador.kt` (versión nueva: aviso, descarga e instalación).
- El último escaneo vive en memoria (`Estado.resultado`): al cerrar la app hay que escanear de nuevo (las huellas quedan en caché, así que es rápido).
- Cómo se publica: push a main → `compilar.yml` compila, revisa con lint (app contra Android 11, módulo contra Android 5.0) y publica la Release según la marca del commit (`wamedia-X.Y.Z.apk` y `wamedia.apk`). Un push solo de `.md` no compila.
- Cómo se prueba: en el celular. En el entorno de Claude no hay SDK de Android: se compila en GitHub Actions, y ahí también se puede correr un emulador: la rama `prueba-chats` (mientras el usuario no la borre) tiene el flujo, el generador de datos inventados (`prueba/gen.py`, con `wa-crypt-tools`) y el guion (`prueba/guion.py`, 48 comprobaciones); las capturas van a la rama `prueba-capturas`. Cómo se arma: `GUIA-TECNICA.md`, «Entorno de Claude para probar».
- Releases: según `ESTANDAR-VERSIONES.md` del repo home (`[major]` / `[minor]` / `[patch]` / `[skip release]` en el commit).
