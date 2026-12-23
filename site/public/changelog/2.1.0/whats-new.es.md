# BananaShot 2.1.0

## La detección encuentra más puntos

La detección ahora mira por segunda vez los huecos entre los puntos que encontró. En nuestras pruebas, el primer resultado tenía más del 99 % de los puntos (98 % en la 2.0.0).

Esta segunda mirada tarda más. Para ir más rápido, abre **Más opciones** en la pestaña Detectar y desactiva **Buscar puntos perdidos**.

## Puede usar tu tarjeta gráfica

En un PC con Windows y una tarjeta gráfica dedicada, o en un Mac con Apple Silicon, la detección ahora puede funcionar en la tarjeta gráfica. En nuestro portátil de pruebas, una hora de vídeo tardó unos 30 minutos con la tarjeta gráfica y unos 50 minutos sin ella. Si la tarjeta gráfica no funciona bien, la app usa el procesador.

## Quién saca, y desde qué lado

La detección ahora lee el sacador y el lado del saque en muchos más puntos. En un partido de prueba, encontró el sacador en 149 de 150 puntos (98 en la 2.0.0). Cuando el saque no encaja con el marcador, la revisión te dice dónde puede estar el error.

## Pequeñas mejoras y correcciones

- **Más opciones** en la pestaña Detectar: el tiempo antes y después de cada peloteo, **Buscar puntos perdidos** y **Usar la GPU**. Si eres nuevo en la app, cada punto empieza 0,5 s antes del peloteo.
- El tiempo del botón **Iniciar detección** cambia con lo que eliges.
- La detección depende menos del sonido del vídeo.
- Después de una detección que salió mal, la app puede pedirte que se lo cuentes al autor. No se envía nada hasta que haces clic en **Enviar**.
- Windows: si falta un archivo de la detección, la app te dice cuál y qué hacer.
