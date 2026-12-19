# Historial de Versiones — Gastos Leydy

> Cada cambio futuro debe incrementar `versionCode` y `versionName` en `app/build.gradle.kts` y registrarse aquí para poder identificar y restaurar cualquier versión exacta.

---

## Versión 6.4 (`versionCode = 64`) — 2026-12-19
- **Cuadros separados por quincena en el menú:** Dentro del menú (`≡`), debajo del botón morado *Editar*, cada quincena ahora queda encerrada en su propio cuadro con borde punteado (verde esmeralda para **Quincena 05** y amarillo para **Quincena 20**) para distinguir claramente a qué quincena pertenecen los botones *Desmarcar todo*, *Eliminar valores* y *Borrar todos los gastos*.
- **Cero oculto al tocar Ingreso Quincenal:** Al tocar o enfocar el campo *Ingreso Quincenal*, desaparece automáticamente el `0` de ayuda (y si tenía un `0` literal se oculta temporalmente mientras escribes, restaurándose si sales sin escribir nada).

## Versión 6.3 (`versionCode = 63`) — 2026-12-19
- **Flechita verde en Ingreso Quincenal:** Se agregó el mismo botón circular verde de confirmación (`.fw .go`) en los campos *Ingreso Quincenal* de Quincena 05 y Quincena 20.
- **Color único por mes:** La etiqueta del mes junto a cada quincena (`.q-per`) ahora cambia automáticamente de color de fondo según el mes (manteniendo **Diciembre** en amarillo `#E4DB35`, y asignando colores distintos con buen contraste a Enero–Noviembre).

## Versión 6.2 (`versionCode = 62`) — 2026-12-19
- **Sin destello del formulario de login:** Si ya existe una sesión guardada de Supabase en el dispositivo, la caja de *Correo*, *Contraseña*, *Entrar* y *Modo local (sin sesión)* se oculta desde el arranque (`#authBox:not(.in)`) para evitar el parpadeo al abrir la app. Si no hay sesión o se cierra sesión, el formulario vuelve a mostrarse automáticamente.

## Versión 6.1 (`versionCode = 61`) — 2026-12-18
- **Actualizaciones automáticas con GitHub Releases:** Se agregó la tarjeta *Actualizaciones de la app* en *Editar* (Ajustes) vinculada al repositorio fijo `jesus823/gastooooos`, con botón *Buscar actualización*, progreso con *Cancelar*, aviso de permiso para apps desconocidas, instalación encima sin perder datos y desplegable *Ver origen (solo lectura)* con candado.
- **Validaciones seguras:** Parser JSON en Kotlin puro (sin `org.json`), solo HTTPS con máximo 5 redirecciones, validación de cabecera ZIP (`PK\x03\x04`) y `packageName` del APK, `FileProvider` limitado a `cache/updates/` y comparación numérica de versiones (`1.2` vs `1.10`).
- **GitHub Actions:** Se creó `.github/workflows/android-release.yml` para compilar y publicar automáticamente cada `push` a `main` en GitHub Releases firmando con `DEBUG_KEYSTORE_BASE64`.

## Versión 6.0 (`versionCode = 60`) — 2026-12-15
- **Espacio más compacto en Gastos Adicionales:** Se redujo la separación entre *Aún no hay gastos.* y el botón naranja *Agregar gasto* para aprovechar mejor el espacio vertical.
- **Flechita verde de guardado:** Se agregó el mismo botón circular verde tipo WhatsApp (`.fw .go`) en los campos *Gasto* y *Valor* de *Gastos Adicionales* para confirmar, formatear miles, guardar y cerrar el teclado al instante.

## Versión 5.9 (`versionCode = 59`) — 2026-12-15
- **Etiqueta visible de versión:** Se agregó `Versión 5.9` en la esquina superior izquierda (encima de *Gastos por quincena*, alineada horizontalmente con *Sincronizado: ...*), tomada automáticamente desde `BuildConfig.VERSION_NAME`.
- **Historial de versiones:** Se creó `VERSION_HISTORY.md` para llevar registro continuo de cada versión compilada.
- **Sin cambios funcionales:** Se mantuvieron intactas las alarmas, sincronización con Supabase, pantalla *Editar*, respaldo por mes y *Gastos Adicionales*.

## Versión 5.8 (`versionCode = 58`) — 2026-12-15
- **Diálogo emergente de eliminación en Gastos Adicionales:** Se restauró el uso del diálogo modal `<dialog id="dlg">` de la página (`¿Seguro quieres eliminar "..."?`) y avisos al marcar pagado sin gasto o valor, eliminando la copia duplicada de `WebViewExportHelper.kt`.
- **Estilo exacto de Gastos Adicionales:** Se igualó el diseño de la tarjeta *Gastos Adicionales* al de `https://gastos-leydy-html.vercel.app/` (filas compactas rosadas/cian, botón `✕`, botón naranja *Agregar gasto*, mensaje `Aún no hay gastos.` y ocultamiento de `#adic` web para evitar duplicados dentro de la app).
- **Base previa preservada:** Incluye respaldo por mes en memoria y nube (`gastos_estado` + `alarm_settings`), retención automática de 7 meses, alarmas y pantalla *Editar*.
