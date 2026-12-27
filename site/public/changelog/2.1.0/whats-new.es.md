# BananaShot 2.1.0

## La detección encuentra más puntos

![Más opciones en la pestaña Detectar: el tiempo antes y después del peloteo, Buscar puntos perdidos y Usar la GPU](options.png)

La detección ahora mira por segunda vez los huecos entre los puntos que encontró. En nuestras pruebas, ahora encuentra cerca del 99 % de los puntos. Algunos los muestra como puntos posibles, y tú decides.

Esta segunda mirada tarda más. Para ir más rápido, abre **Más opciones** en la pestaña Detectar y desactiva **Buscar puntos perdidos**.

## Puede usar tu tarjeta gráfica

En un PC con Windows y una tarjeta gráfica dedicada, o en un Mac con Apple Silicon, la detección ahora puede funcionar en la tarjeta gráfica. En nuestro portátil de pruebas, una hora de vídeo tardó de 30 a 40 minutos con la tarjeta gráfica, y unos 50 minutos o más sin ella. Si la tarjeta gráfica no funciona bien, la app usa el procesador.

## Quién saca, y desde qué lado

La detección ahora lee el sacador y el lado del saque en muchos más puntos. En un partido de prueba, encontró el sacador en 149 de 150 puntos (98 en la 2.0.0). Cuando el saque no encaja con el marcador, la revisión te dice dónde puede estar el error.

## Pequeñas mejoras y correcciones

- Los vídeos con puntos que encontró la detección ahora llevan una pequeña marca de agua de BananaShot. Así más gente conoce la app. Puedes quitarla cuando quieras, gratis, en **Ajustes del marcador**.
- Varios archivos de vídeo de un partido ahora pueden tener otro número de fotogramas por segundo (por ejemplo, 30 y 50 fps), otro sonido o ningún sonido. La exportación puede usar el valor más alto de los archivos. Si un archivo tiene otro tamaño de imagen, otra rotación u otro formato de vídeo, la app te dice cuál es.
- **Más opciones** en la pestaña Detectar: el tiempo antes y después de cada peloteo, **Buscar puntos perdidos** y **Usar la GPU**. Si eres nuevo en la app, cada punto empieza 0,5 s antes del peloteo.
- El tiempo del botón **Iniciar detección** cambia con lo que eliges.
- Si una detección sale mal, la app puede preguntarte qué falló. No se envía nada hasta que haces clic en **Enviar**.
- Windows: si falta un archivo de la detección, la app te dice cuál y qué hacer.
- En Colores y Encuadre, la barra de búsqueda ahora muestra solo la parte recortada del vídeo, como en la pestaña Puntos.
