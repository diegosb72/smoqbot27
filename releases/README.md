# APK de PackOpener

- `PackOpener-Smoq27-v2.2.apk`: APK original incluido en el proyecto.
- `PackOpener-Smoq27-v2.3-debug.apk`: versión con la interfaz rediseñada,
  compilada y probada en Android 14 mediante GitHub Actions. Es una **compilación
  de pruebas (debug)**, no una versión firmada para producción.

Las firmas de la versión 2.2 y la compilación 2.3 pueden ser diferentes. En ese
caso Android no permitirá actualizarla directamente: desinstalar la versión
anterior podría borrar sus ajustes y datos. Guarda lo que necesites antes.

La prueba automática comprueba el arranque y los ajustes; no verifica el bot con
el juego real. Las compilaciones también quedan disponibles temporalmente como
artefactos de GitHub Actions.
