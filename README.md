# MathPad

Editor de procedimientos matemáticos para Android. El estudiante escribe su
procedimiento línea a línea, fórmulas y texto, y lo entrega en PDF, imagen o
Markdown para la IA. **Funciona sin internet**: la app no pide ese permiso.

Desde la v1.0.0 es una app nativa (Kotlin + Jetpack Compose). Las versiones 0.0.x
eran una web empaquetada con Capacitor; al instalar la 1.0.0 encima, sus
procedimientos se migran solos en el primer arranque.

---

## Requisitos

- **JDK 25**
- **Android SDK** con la plataforma 37.2 (Android Studio la instala; o las
  command-line tools: `sdkmanager "platforms;android-37.2" "build-tools;37.0.0"`)
- `android/local.properties` con `sdk.dir=/ruta/al/sdk` si `ANDROID_HOME` no está definido

## Comandos

Todo desde `android/`:

```bash
./gradlew testDebugUnitTest      # tests (JVM, sin dispositivo)
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug           # instala en el teléfono o emulador conectado
```

APK de release local (sin keystore sale sin firmar):

```bash
./gradlew assembleRelease -PappVersionName=1.0.0 -PappVersionCode=100
```

`versionCode` tiene que ser mayor que el de la versión instalada, o Android no la
deja instalar encima.

## Versiones

[Versionado semántico](https://semver.org/lang/es/). El número sale del tag:
`git tag v1.0.0 && git push origin v1.0.0` lanza el workflow *Release APK*, que
publica `MathPad-v1.0.0.apk` firmado. El `versionCode` es el número de ejecución
de GitHub Actions, que siempre crece.

## Firma

El release se firma con el keystore guardado en los secretos del repositorio
(`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`).
Guarda el keystore y su contraseña: sin ese archivo no se pueden publicar
actualizaciones de la misma app nunca más. Y la 1.0.0 solo se instala encima de
la 0.0.x si va firmada con el mismo.

## Compilar sin Android Studio (GitHub Actions)

1. Pestaña **Actions** → workflow *Build APK* → **Run workflow**.
   También corre solo con cada push a `main`. Si un test falla, no hay APK.
2. Al terminar, descarga el artefacto `mathpad-debug-apk` (viene en .zip).
3. Pásalo al teléfono e instálalo permitiendo «instalar apps desconocidas».

## Estructura

```
android/app/src/main/java/com/sebas/mathpad/
  core/      árbol de la fórmula, LaTeX de ida y vuelta, editor con cursor
  render/    composición tipográfica sobre Canvas (pantalla, PNG y PDF)
  data/      procedimientos, docs.json y la migración desde la 0.0.x
  ui/        pantalla del editor, teclado matemático, hojas de menú y entrega
  export/    PDF, imagen, Markdown, guardar en Documents/MathPad y compartir
android/app/src/test/   tests JVM
android/app/src/main/res/font/   KaTeX Main y Math-Italic
```

Los procedimientos se guardan en `docs.json` dentro de la app, con el mismo
formato que la versión web (`mathpad:docs:v2`). Las fórmulas se guardan en LaTeX:
lo que el motor no entiende se muestra tal cual y no se reescribe hasta que el
estudiante edita esa línea.

## Licencia

MIT. Ver [LICENSE](LICENSE). Las fuentes de `res/font` son de
[KaTeX](https://github.com/KaTeX/KaTeX) (MIT).
