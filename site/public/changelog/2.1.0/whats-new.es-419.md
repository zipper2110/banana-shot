# BananaShot 2.1.0

## La detección encuentra más puntos

![Más opciones en la pestaña Detectar: el tiempo antes y después del peloteo, Buscar puntos perdidos y Usar la GPU](options.png)

La detección ahora revisa por segunda vez los huecos entre los puntos que encontró. En nuestras pruebas, ahora encuentra cerca del 99 % de los puntos. Algunos los muestra como puntos posibles, y tú decides.

Esta segunda revisión tarda más. Para ir más rápido, con menos precisión, abre **Más opciones** en la pestaña Detectar y desactiva **Buscar puntos perdidos**.

## Puede usar tu tarjeta de video

![Una pelota de tenis sobre un chip de computadora que brilla](gpu.png)

Tanto en Windows como en Mac, la detección ahora puede funcionar en la tarjeta de video. En nuestras pruebas, tardó cerca de un 50 % menos. Si la tarjeta de video no funciona bien, la app usa el procesador.

## Quién saca, y desde qué lado

La detección ahora lee el sacador y el lado del saque en muchos más puntos. En nuestras pruebas, ahora encuentra al sacador en cerca del 98 % de los puntos, frente a cerca del 65 % en la 2.0.0. Cuando el saque no coincide con el marcador, la revisión te dice dónde puede estar el error.

## Cada punto en su propio video

¿Quieres terminar el video en otro editor? En la pestaña Exportar, elige **Solo puntos** o **Solo favoritos**, haz clic en la flecha junto a **Exportar** y elige **Exportar puntos como videos separados**. Cada punto se guarda en su propio archivo, con el marcador y los comentarios si están activados.

## Archivos de video diferentes en un mismo partido

Nos lo pidieron nuestros usuarios. Los archivos de video de un partido ahora pueden tener otro número de fotogramas por segundo (por ejemplo, 30 y 50 fps), otro sonido o ningún sonido. La exportación puede usar el valor más alto de los archivos. Si un archivo tiene otro tamaño de imagen, otra rotación u otro formato de video, la app te dice cuál es.

No tenemos archivos de video así. Si tienes alguno, pruébalo y cuéntanos cómo funciona: abre **Más**, luego **Contacto**, y haz clic en **Enviar opinión**.

## Pequeñas mejoras y correcciones

- En Colores y Encuadre, la barra de búsqueda ahora muestra solo la parte recortada del video, como en la pestaña Puntos.
- Vista previa de la exportación: puedes hacer la ventana más grande, muestra el número del punto que se reproduce, y **Ir al punto** abre ese punto en la pestaña Puntos.
- Los proyectos de otros deportes ya no tienen la pestaña Detectar. Lamentamos que pareciera que la detección podía funcionar con otros deportes. Es solo para tenis y, por desgracia, por ahora no podemos ofrecerla para otros deportes.
- **Más opciones** en la pestaña Detectar: el tiempo antes y después de cada peloteo, **Buscar puntos perdidos** y **Usar la GPU**. Si eres nuevo en la app, cada punto empieza 0.5 s antes del peloteo.
- El tiempo del botón **Iniciar detección** cambia según lo que eliges.
- Si una detección sale mal, la app puede preguntarte qué falló. No se envía nada hasta que haces clic en **Enviar**.
- Windows: si falta un archivo de la detección, la app te dice cuál y qué hacer.
- Revisión: la estrella y la tecla A marcan un punto como favorito, como en la pestaña Puntos. Cuando todos los puntos están revisados, puedes terminar la revisión, y los puntos posibles quedan guardados.
- Revisión: un clic en un ganador en un punto posible ahora lo convierte en un punto con ese ganador. Antes, el clic iba al punto anterior.
- El tiempo restante de una detección se acerca más al tiempo real, y la barra de progreso ya no retrocede.
- Si recortas un video que grabaste con el celular en vertical, el recorte ahora corta la parte correcta de la imagen, en la vista previa y en la exportación.
- Los videos con puntos que encontró la detección ahora llevan una pequeña marca de agua de BananaShot. Así más gente conoce la app. Puedes quitarla cuando quieras, gratis, en **Ajustes del marcador**.
