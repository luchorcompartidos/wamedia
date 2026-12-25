# WAMedia

App Android (Android 11+) para inspeccionar la carpeta Media de WhatsApp: archivos más pesados, archivos repetidos (mismo contenido en varios lugares: reenviados, enviados y recibidos) y una carpeta «Revisar» para sacarlos de WhatsApp sin borrarlos de entrada. Sirve para liberar espacio y achicar la copia de seguridad de WhatsApp.

También los muestra **por chat**: se busca un contacto o un grupo y se ven, abren o sacan los archivos de esa conversación. Para eso lee, en el teléfono, la copia de seguridad de WhatsApp cifrada de extremo a extremo con la clave de 64 dígitos del usuario. No usa el texto de los mensajes ni manda nada afuera.

- Descarga: https://github.com/luchorcompartidos/wamedia/releases/latest/download/wamedia.apk
- Módulo reutilizable: `wamedia-core` (escaneo, huellas, duplicados, carpeta Revisar y lectura de chats, sin pantallas, minSdk 21), pensado para sumarse a otras apps.
