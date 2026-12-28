# BananaShot 2.1.0

## La detección encuentra más puntos

![Más opciones en la pestaña Detectar: el tiempo antes y después del peloteo, Buscar puntos perdidos y Usar la GPU](options.png)

La detección ahora mira por segunda vez los huecos entre los puntos que encontró. En nuestras pruebas, ahora encuentra cerca del 99 % de los puntos. Algunos los muestra como puntos posibles, y tú decides.

Esta segunda mirada tarda más. Para ir más rápido, abre **Más opciones** en la pestaña Detectar y desactiva **Buscar puntos perdidos**.

## Puede usar tu tarjeta gráfica

En un PC con Windows y una tarjeta gráfica dedicada, o en un Mac con Apple Silicon, la detección ahora puede funcionar en la tarjeta gráfica. En nuestro portátil de pruebas, una hora de vídeo tardó de 30 a 40 minutos con la tarjeta gráfica, y unos 50 minutos o más sin ella. Si la tarjeta gráfica no funciona bien, la app usa el procesador.

## Quién saca, y desde qué lado

La detección ahora lee el sacador y el lado del saque en muchos más puntos. En un partido de prueba, encontró el sacador en 149 de 150 puntos (98 en la 2.0.0). Cuando el saque no encaja con el marcador, la revisión te dice dónde puede estar el error.

## Cada punto en su propio vídeo

¿Quieres terminar el vídeo en otro editor? En la pestaña Exportar, elige **Solo puntos** o **Solo favoritos**, haz clic en la flecha junto a **Exportar** y elige **Exportar puntos como vídeos separados**. Cada punto se guarda en su propio archivo, con el marcador y los comentarios si están activados.

## Pequeñas mejoras y correcciones

- Los vídeos con puntos que encontró la detección ahora llevan una pequeña marca de agua de BananaShot. Así más gente conoce la app. Puedes quitarla cuando quieras, gratis, en **Ajustes del marcador**.
- Varios archivos de vídeo de un partido ahora pueden tener otro número de fotogramas por segundo (por ejemplo, 30 y 50 fps), otro sonido o ningún sonido. La exportación puede usar el valor más alto de los archivos. Si un archivo tiene otro tamaño de imagen, otra rotación u otro formato de vídeo, la app te dice cuál es.
- **Más opciones** en la pestaña Detectar: el tiempo antes y después de cada peloteo, **Buscar puntos perdidos** y **Usar la GPU**. Si eres nuevo en la app, cada punto empieza 0,5 s antes del peloteo.
- El tiempo del botón **Iniciar detección** cambia con lo que eliges.
- Si una detección sale mal, la app puede preguntarte qué falló. No se envía nada hasta que haces clic en **Enviar**.
- Windows: si falta un archivo de la detección, la app te dice cuál y qué hacer.
- En Colores y Encuadre, la barra de búsqueda ahora muestra solo la parte recortada del vídeo, como en la pestaña Puntos.
- Vista previa de la exportación: puedes hacer la ventana más grande, muestra el número del punto que se reproduce, y **Ir al punto** abre ese punto en la pestaña Puntos.
- Revisión: la estrella y la tecla A marcan un punto como favorito, como en la pestaña Puntos. Cuando todos los puntos están revisados, puedes terminar la revisión, y los puntos posibles quedan guardados.
- Revisión: un clic en un ganador en un punto posible ahora lo convierte en un punto con ese ganador. Antes, el clic iba al punto anterior.
- El tiempo restante de una detección se acerca más al tiempo real, y la barra de progreso ya no retrocede.
- Los proyectos de otros deportes no tienen la pestaña Detectar, porque la detección es solo para tenis.
- El recorte de un vídeo con una etiqueta de rotación, por ejemplo un vídeo de móvil grabado en vertical, ahora sale bien en la vista previa y en la exportación.
