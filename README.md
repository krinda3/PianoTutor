# PianoTutor

App de Android para practicar canciones al piano a partir de archivos MIDI.
Muestra las notas cayendo sobre un teclado de piano y suena con un piano sintetizado.

## Qué hace

- Abre archivos `.mid` sueltos o recorre una carpeta (se recuerda la elección).
- Detecta las pistas de piano y muestra solo esas; se puede cambiar la selección.
- Notas cayendo sobre un teclado que se ajusta al rango de la canción.
- Velocidad de 25 % a 200 % sin cambiar el tono.
- Bucle por compases.
- Botones **MI** / **MD** para silenciar la mano izquierda o la derecha
  (con una sola pista, el corte entre manos es el Do central).
- Respeta el pedal de resonancia del archivo.
- Primero se preparan los ajustes en vertical; al pulsar **Tocar** la pantalla pasa a horizontal.

## Sonido

El piano es sintetizado por la propia app (síntesis aditiva con armónicos inarmónicos,
cuerdas desafinadas y golpe de martillo). No usa muestras grabadas.

## Compilar

Requiere Android Studio (o JDK 17+ y el SDK de Android con la plataforma 36).

```
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

El APK queda en `app/build/outputs/apk/debug/`. Crea tu propio `local.properties`
con `sdk.dir=...` si compilas fuera de Android Studio.

## Licencia

MIT, ver [LICENSE](LICENSE). Los archivos MIDI que uses con la app tienen sus propios derechos.
