# PackOpener Smoq27 — Resumen del desarrollo

> Historia completa del proyecto: qué se hizo, qué problemas salieron, cómo se
> resolvieron, cómo está hecho el código y la cronología versión a versión.
> Desarrollado en diciembre de 2026 para un Vivo V40 (sin root).

---

## 1. Qué es

**PackOpener Smoq27** es una app Android que automatiza la apertura de sobres en
*Smoq Games 27*: salta animaciones, guarda/vende las cartas según se configure,
compra y abre sobres de forma continua, maneja el popup de **BONUS** y elige
automáticamente en las pantallas de **player pick** (1 carta de 3). El bot decide
cuándo parar (reserva de monedas, máximo de sobres, vigilantes de bloqueo).

**Restricción de diseño:** el teléfono no tiene root y no se quiere riesgo de
"brick", así que todo se hace con **Accessibility Service + MediaProjection +
OCR (ML Kit, 100% offline)** — sin root, sin servidores externos.

---

## 2. Cronología del desarrollo

| Versión | Qué trajo | Resultado |
|---|---|---|
| **v1.0** | Prototipo: OCR + toques, flujo básico (skip, resultado, modo continuo), popup BONUS con `OK`. | Base funcional |
| **v1.1–v1.3** | Ajuste del "toque extra" tras SKIP para avanzar de pantalla: 45% de alto, luego 84%. | ❌ Rechazadas: el toque caía sobre la carta o no avanzaba |
| **v1.4** | Toque extra a los 0,3 s. | ❌ Rechazada: "vende todos los duplicados" (el toque caía en la pantalla de resultados) |
| **v1.5** | Toque extra **0,15 s después del SKIP, en la MISMA zona del SKIP** (+ respaldo cauteloso a los 3–8 s). | ✅ **Aceptada** ("ahora sí") — el flujo clave quedó resuelto |
| **v1.6** | **AutoPicker** (elegir 1 de 3 cartas): prioridad a jugadores favoritos, luego "NUEVA", luego mayor valoración; pantalla de búsqueda → parar y avisar. | ✅ |
| **v1.7** | AutoPicker **calibrado con capturas reales** del juego: disposición en triángulo (2 arriba + 1 abajo), badge NUEVA, punto de toque seguro (centro, 35% del alto). | ✅ |
| **v1.8** | Fix del "doble toque" en el pick (abría la info de la carta). | ⚠️ Parcial — la validación de nombre era demasiado exigente |
| **v1.9** | Flujo definitivo del pick: **tocar la carta UNA vez → NEXT PACK**, margen anti-repetición de 2 s (el usuario pidió quitar la limitación larga de 5 s). | ✅ |
| **v2.0** | Primer rediseño estético (tema oscuro estilo Linear). | ❌ Rechazado por el usuario ("AI slop") |
| **v2.1** | Rediseño tomando referencias reales de galerías de diseño (Refero/Mobbin), estilo acorde al juego + guiño a Sergio Camello (petición del usuario). Fix del atasco en picks. | ✅ |
| **v2.2** | Fix del **atascado en player picks con cartas especiales** (héroes/iconos, p. ej. GUARÍN): lectura de valoración robusta + red de recuperación anti-bloqueo. | ✅ Versión actual |
| **Repo** | Carpeta "para github": código + CI (GitHub Actions) + APK en `releases/`. | ✅ |

**Tests del usuario:** flujo principal confirmado con la v1.5 ("ahora sí"), popup
BONUS **aprobado** ("lo del bonus lo hace bien"), pick con un toque + NEXT PACK
probado en v1.9.

---

## 3. Problemas encontrados y cómo se solucionaron

### 3.1 El toque de avance tras SKIP (v1.2 → v1.5)
- **Problema:** tras pulsar SKIP hay una pantalla intermedia con la carta grande
  que exige un toque extra para pasar a los resultados. Las primeras posiciones
  (45% y 84% de alto) caían sobre la carta o no avanzaban; el toque a los 0,3 s
  llegaba tarde y caía en la pantalla de resultados → **vendía duplicados**.
- **Solución (v1.5):** registrar la zona donde se pulsó SKIP y, **0,15 s después,
  tocar el centro exacto de esa misma zona** (±4 px, con pequeño jitter humano).
  Se cancela si en pantalla hay etiquetas bloqueantes. Respaldo único a los 3–8 s
  si nada avanza.

### 3.2 Doble toque en el pick (v1.8–v1.9)
- **Problema:** tras elegir carta, un segundo toque rápido volvía a pulsarla en
  la pantalla de resultado → abría la **información** de la carta y no se podía
  avanzar. Causa: el motor re-tocaba con un fotograma antiguo de la pantalla de
  pick (~0,75 s de retraso del OCR).
- **Solución:** tocar **una sola vez** y pasar a NEXT PACK; margen anti-repetición
  de 2 s (el usuario rechazó la primera versión de 5 s por ser excesiva); se
  limpian los toques de respaldo pendientes al elegir; la pantalla de resultado ya
  no puede confundirse con un pick.

### 3.3 Atasco en picks con cartas especiales — el caso GUARÍN (v2.2)
- **Problema:** con cartas de diseño especial (héroes/iconos) el bot se quedaba
  parado en la pantalla de elección. Dos causas:
  1. El número de valoración aparece en **otra posición** y se salía de la zona
     fija de lectura → la carta "no existía".
  2. OCR a veces **une nombre y número** en un solo bloque ("GUARÍN 89") y el
     filtro antiguo solo aceptaba bloques puramente numéricos.
  Si el bot no veía al menos 2 de las 3 cartas, no tocaba nada y el vigilante lo
  acababa deteniendo.
- **Solución:** la valoración se busca ahora con **regex dentro de cualquier
  texto** de la zona (los bloques fusionados valen), con **zonas ampliadas y
  reintento** si la zona base falla; el detector de pantalla de resultado se
  blindó ("SELL" solo cuenta con dígitos o ALL/DUPLICATES, para que nombres como
  "SELLÉS" no confundan); y se añadió una **red de recuperación**: si en 20 s no
  se ve nada con AutoPick activo, se toca la carta de abajo (o se avisa en modo
  seguro) — **ya no puede quedarse colgado**.

### 3.4 Diseño de la app (v2.0 → v2.1)
- **Problema:** el primer rediseño (tema oscuro minimalista) no gustó ("evita que
  sea AI slop").
- **Solución:** se estudiaron referencias reales de galerías de diseño
  (Refero/Mobbin) y se rehízo con un lenguaje visual propio, acorde al estilo del
  juego, con detalle especial pedido por el usuario (una foto de **Sergio
  Camello**, jugador del Rayo Vallecano, en la interfaz).

### 3.5 Robustez del OCR
- Acentos y caracteres especiales (Ç, Ğ, Ş, Í…): normalización Unicode para las
  listas de prioridad (búsqueda bidireccional de nombres).
- Falsos positivos: se filtran palabras de posición (ST, CDM…), estadísticas
  (PAC, SHO…) y textos de interfaz al extraer nombres.
- Pantalla de **búsqueda de jugador** (Subir captura / Quitar): el bot **se para
  antes de seleccionar a nadie y avisa** (requisito explícito).
- El propio panel flotante puede ser leído por el OCR al quedar sobre el juego:
  sus textos se **sustituyen por sinónimos** para que nunca imiten botones
  (NEXT PACK, SELL, SKIP…) del juego.

### 3.6 Compilación en un entorno con poca RAM
- Gradle se quedaba sin memoria (OOM/Metaspace) en un entorno de 1,9 GB.
- **Solución:** compilación en **dos fases** (`compileDebugKotlin` y luego
  `assembleDebug`), un único JVM pequeño (`-Xmx640m`, Metaspace 256m,
  `UseSerialGC`), `--no-daemon --max-workers=1` y limpieza de demonios por PID.
- Trampa aprendida: `pkill -f GradleDaemon` mataba al propio comando (coincidía
  con su propia línea de órdenes) → matar solo por PID.
- El tamaño en bytes del APK **no identifica la versión** (varias versiones
  coinciden en tamaño) → se verifica con `aapt` (versionName) y cadenas del dex.

### 3.7 Vivo V40 (Funtouch OS)
- El sistema mata apps en segundo plano: se documentó la configuración necesaria
  (batería "sin restricciones", inicio automático, superposición, accesibilidad)
  y un toque manual por sesión para el permiso de captura de pantalla (Android 14).

---

## 4. Resumen del código

**Stack:** Kotlin · minSdk 26 · target 34 · AGP 8.6.1 · Gradle 8.9 ·
ML Kit Text Recognition 16.0.1 (modelo **incluido en el APK, 100% offline**) ·
APK ~46 MB.

**Arquitectura** (paquete `com.arena.packopener`):

| Archivo | Responsabilidad |
|---|---|
| `TapService` | Accessibility Service: ejecuta toques reales (GestureDescription), con jitter y retrasos humanos. |
| `CaptureService` | Servicio en primer plano con MediaProjection: captura fotogramas, lanza el OCR, ejecuta el "toque post-acción" a los 150 ms, aplica criterios de parada (reserva de monedas, máx. sobres, 180 min, vigilante de 45 s sin progreso). |
| `OcrAnalyzer` | OCR con ML Kit: líneas de texto + rectángulos, todo offline. |
| `BotBrain` | El motor de decisiones (reglas por prioridad) y su estado. |
| `PickParser` | La pantalla "elige 1 de 3" (triángulo): localiza las 3 cartas, lee valoración/badge NUEVA/nombre, decide cuál tocar y en qué punto exacto. |
| `OverlayController` | Panel flotante arrastrable con LED de estado (verde/ámbar), pausa y cierre; textos saneados para el OCR. |
| `MainActivity` + `activity_main.xml` | Interfaz en español: permisos, acción final configurable (SAVE ALL / SELL DUPLICATES / SELL ALL), modo continuo, reserva de monedas, máx. sobres, velocidad y sección AUTOPICKER (modo seguro, lista de prioridad). |
| `Prefs` | Persistencia de la configuración. |

**Reglas del motor (por prioridad):**
1. Pantalla de búsqueda de jugador → **parar y avisar** (sin tocar).
2. **AutoPick** (si está activo): elegir según criterios y tocar UNA vez; luego
   NEXT PACK. Con detección de pantalla de resultado y recuperación anti-bloqueo.
3. **SKIP / SALTAR / OMITIR** → saltar animación + toque de avance a los 0,15 s.
4. **Popups (BONUS…)** → botón `OK` de la familia estricta; **nunca** `GO TO CARDS`
   (sus posiciones alternan, por eso se identifican por OCR y no por coordenadas).
5. **Resultados** → acción final configurada; cuenta sobres.
6. **NEXT PACK / OPEN / BUY…** → flujo continuo de sobres.
7. Respaldo cauteloso único si nada avanza.

**Criterios del AutoPick (en orden):**
1. Lista de **prioridad máxima** del usuario (nombres con normalización de acentos).
2. Carta marcada como **NUEVA** (badge naranja).
3. Mayor **valoración** (el número grande de la carta, no la media de stats).

**Diseño (v2.1–2.2):** tema con degradado, secciones tipo tarjeta, botones con
ripple, icono adaptativo, splash con logo, LED de estado con pulso.

**CI:** `.github/workflows/build.yml` compila el APK en GitHub Actions y publica
una Release automáticamente al etiquetar `v*`.

---

## 5. Decisiones técnicas clave

- **Sin root, sin riesgo:** solo APIs públicas (accesibilidad + captura + OCR).
- **OCR offline:** cero datos salen del teléfono; el modelo viaja dentro del APK.
- **Los botones se localizan por su TEXTO, no por coordenadas fijas**: el juego
  alterna posiciones (el popup BONUS es el ejemplo claro), así que el bot lee la
  pantalla y actúa sobre lo que ve.
- **Modo seguro del AutoPicker** (por defecto activado): avisa cuál elegiría sin
  tocar, hasta que el usuario confíe y lo desactive.
- **El bot no se para solo**: cada pantalla problemática tiene ruta de escape
  (avisos, reintentos, recuperación) y, como último recurso, el vigilante de 45 s.
