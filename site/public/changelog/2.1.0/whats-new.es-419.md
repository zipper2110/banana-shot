# BananaShot 2.1.0

## La detección encuentra más puntos

![Más opciones en la pestaña Detectar: el tiempo antes y después del peloteo, Buscar puntos perdidos y Usar la GPU](options.png)

La detección ahora revisa por segunda vez los huecos entre los puntos que encontró. En nuestras pruebas, ahora encuentra cerca del 99 % de los puntos. Algunos los muestra como puntos posibles, y tú decides.

Esta segunda revisión tarda más. Para ir más rápido, abre **Más opciones** en la pestaña Detectar y desactiva **Buscar puntos perdidos**.

## Puede usar tu tarjeta de video

En una PC con Windows y una tarjeta de video dedicada, o en una Mac con Apple Silicon, la detección ahora puede funcionar en la tarjeta de video. En nuestra laptop de pruebas, una hora de video tardó de 30 a 40 minutos con la tarjeta de video, y unos 50 minutos o más sin ella. Si la tarjeta de video no funciona bien, la app usa el procesador.

## Quién saca, y desde qué lado

La detección ahora lee el sacador y el lado del saque en muchos más puntos. En un partido de prueba, encontró el sacador en 149 de 150 puntos (98 en la 2.0.0). Cuando el saque no coincide con el marcador, la revisión te dice dónde puede estar el error.

## Pequeñas mejoras y correcciones

- Los videos con puntos que encontró la detección ahora llevan una pequeña marca de agua de BananaShot. Así más gente conoce la app. Puedes quitarla cuando quieras, gratis, en **Ajustes del marcador**.
- Varios archivos de video de un partido ahora pueden tener otro número de fotogramas por segundo (por ejemplo, 30 y 50 fps), otro sonido o ningún sonido. La exportación puede usar el valor más alto de los archivos. Si un archivo tiene otro tamaño de imagen, otra rotación u otro formato de video, la app te dice cuál es.
- **Más opciones** en la pestaña Detectar: el tiempo antes y después de cada peloteo, **Buscar puntos perdidos** y **Usar la GPU**. Si eres nuevo en la app, cada punto empieza 0.5 s antes del peloteo.
- El tiempo del botón **Iniciar detección** cambia según lo que eliges.
- Si una detección sale mal, la app puede preguntarte qué falló. No se envía nada hasta que haces clic en **Enviar**.
- Windows: si falta un archivo de la detección, la app te dice cuál y qué hacer.
- En Colores y Encuadre, la barra de búsqueda ahora muestra solo la parte recortada del video, como en la pestaña Puntos.
