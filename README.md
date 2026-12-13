# PackOpener Smoq27

Abridor automático inteligente de sobres para **Smoq Games 27** (Android, sin root).

## Qué hace
- **Salta las animaciones** (pulsa `SKIP`) y **0,15 s después da un toque extra en la MISMA zona del `SKIP`** para pasar a la zona de `SAVE ALL` (si aparece el popup de bonus, primero `OK` y después el toque).
- **Gestiona el popup de bonus** (botones `GO TO CARDS` / `OK`: pulsa `OK` aunque los botones cambien de posición — los detecta por su texto, no por coordenadas fijas).
- **Guarda las cartas** (`SAVE ALL` por defecto; configurable a `SELL DUPLICATES` / `SELL ALL`) y pasa al **siguiente sobre** (`NEXT PACK`).
- **Modo continuo** (opcional): compra y abre sobres de forma continua, con paradas automáticas:
  - reserva de monedas configurable (lee el contador de la pantalla),
  - máximo de sobres por sesión,
  - máximo 3 h por sesión,
  - parada de seguridad si 45 s no reconoce ninguna pantalla.
- **Toques humanos**: retardos aleatorios (80–620 ms) y micro-desfase en cada toque.

## Instalación en el Vivo V40
1. Copia `PackOpener-Smoq27-v1.0.apk` al teléfono e instálalo (permite "instalar apps desconocidas" si lo pide).
2. Abre **PackOpener Smoq27** y concede los 4 permisos (la app te lleva a cada ajuste):
   - **Accesibilidad** → activa «Toque automático PackOpener».
   - **Superponer sobre otras apps**.
   - **Notificaciones**.
   - **Batería sin restricciones**.
3. En Ajustes › Batería de Vivo, además pon la app en **Sin restricciones** y permite el **inicio automático** (Funtouch OS mata apps en segundo plano).
4. Abre el juego, ve a la pantalla de sobres, vuelve a la app y pulsa **▶ INICIAR BOT**.
5. Android pedirá **una vez por sesión** confirmar la captura de pantalla ("Iniciar ahora") — es obligatorio del sistema.
6. Aparece el **panel flotante** con estado, pausa (⏸) y cierre (✕). La pantalla se mantiene encendida mientras el bot corre.

## Configuración (pestaña de la app)
| Opción | Por defecto | Descripción |
|---|---|---|
| Acción al terminar cada sobre | SAVE ALL | SAVE ALL / SELL DUPLICATES / SELL ALL |
| Modo continuo | Apagado | Compra/abre sobres seguidos (botones OPEN/BUY/CONFIRM) |
| Reserva de monedas | 50.000.000 | Para antes de bajar de esa cantidad |
| Máximo de sobres | 50 | Por sesión |
| Velocidad | Normal | Lenta (más segura) / Normal / Rápida |

## Cómo funciona por dentro
- **Servicio de accesibilidad** → toca la pantalla (`dispatchGesture`), sin root.
- **Captura de pantalla (MediaProjection) + OCR offline (ML Kit)** → lee los botones (`SKIP`, `OK`, `SAVE ALL`, `NEXT PACK`…), en inglés y español.
- **Motor de decisiones por prioridad**: SKIP → bonus (OK) → acción final → NEXT PACK → compra (solo modo continuo).
- El OCR se ejecuta ~2 veces/segundo; si la pantalla cambia de idioma o de textos, ajusta las palabras clave en `app/src/main/java/com/arena/packopener/BotBrain.kt`.

## Modo AutoPicker (1 de 3 cartas)
- **Prioridad máxima**: lista de jugadores (uno por línea) → si aparecen, se eligen siempre.
- **Carta NUEVA** primero; si las 3 son repetidas, la de **mayor valoración**.
- Si detecta la pantalla de **«buscar jugador»** → **para sin tocar nada** y notifica.
- **Modo seguro**: avisa de qué elegiría sin tocar (recomendado la primera vez).

## Compilar desde código (opcional)
- **Android Studio**: abrir la carpeta `PackOpener/` y *Run*.
- **GitHub Actions**: sube esta carpeta a un repo de GitHub; el workflow `.github/workflows/build.yml` compila el APK automáticamente (pestaña Actions) y crea Release al subir un tag `v*`.

## Aviso
Automatizar el juego puede ir contra sus condiciones de uso; úsalo bajo tu responsabilidad.
