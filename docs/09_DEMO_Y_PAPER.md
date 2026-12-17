# Guion de exposición y demostración

Usar un directorio nuevo. Para una exposición breve preparar de antemano la ejecución completa y sus CSV. La validación de los índices comprueba cada entrada y puede durar varios minutos. La prueba de consola permite repetir en vivo el mismo recorrido con 100 líneas extraídas del libro original.

## Secuencia de los cinco integrantes

1. **Marco** abre el libro sin editarlo, identifica ambas hojas y las ocho columnas. Explica que se cuentan líneas y hay 805 588 aceptadas. Ejecuta IMPORTAR, muestra los rechazos y localiza el primer ID en el mapa de origen.
2. **Brickzon** usa ESTADO y BUSCAR_ID 1 para explicar la cabecera de 64 bytes, la longitud variable, el estado en offset + 4 y el salto al segundo registro. El primer importe resulta de 12 unidades por 6,95 GBP. El acceso por posición fija de DataIndex.java no sirve para calcular estos offsets.
3. **Poma** muestra los tres archivos de índice y ejecuta INDEX 1. Explica las corridas en disco, la fusión externa, el límite inferior de SKU y el intervalo de fecha. Compara la lectura por ID con la de varias líneas del mismo producto.
4. **Ángel** ejecuta INDEX 4 y ESTADO. Explica el paso de pendiente a reservada y terminada, el estado fallido, la persistencia y el cierre con join. Muestra cuatro tareas terminadas. Los trabajadores tienen RAF propios y procesan segmentos disjuntos. La cola de la práctica del profesor se tomó como referencia conceptual.
5. **Aldana** muestra la baja de la primera línea, compara el tamaño antes y después de PACK y lee el nuevo CURRENT. Confirma la ausencia del ID 1 y el desplazamiento del ID 2 al byte 64. Explica qué ocurre si se interrumpe la publicación.
6. **Marco** cierra con las medianas, la equivalencia de huellas y el costo de las fases secuenciales. Explica por qué conviene medir por separado INDEX y PACK.

## Comandos en la consola

```text
IMPORTAR "online_retail_II.xlsx" 4
ESTADO
BUSCAR_ID 1
BUSCAR_ID 2
INDEX 1
BUSCAR_SKU 85048 3
BUSCAR_FECHA 2009-12-01 --limite 3
INDEX 4
ESTADO
ELIMINAR 1
BUSCAR_ID 1
ESTADO
PACK 4
BUSCAR_ID 1
BUSCAR_ID 2
ESTADO
BENCHMARK "online_retail_II.xlsx" out/exposicion
SALIR
```

Ajustar la ubicación del libro y elegir una carpeta de mediciones libre. Los números de generación dependen de cuántas reconstrucciones se ejecutaron. En otra terminal de solo lectura, mostrar CURRENT con Get-Content o cat cuando la aplicación esté en espera. La prueba de consola automatiza una sola reconstrucción explícita.

## Artículo asignado

Sharma, H. (2019). [High Performance Computing in Cloud Environment](https://hal.science/hal-04686419v1/document). *International Journal of Computer Engineering and Technology*, 10(5), 183–210. HAL registró la versión 1 el 4 de septiembre de 2024. Las páginas siguientes corresponden a la numeración impresa. El PDF añade una portada de HAL.

| Páginas | Lectura del artículo | Aplicación al proyecto |
|---|---|---|
| 183–185 | El autor estudia arquitectura, rendimiento y optimización del cómputo de alto rendimiento en la nube. | El alcance local de nuestro proyecto limita la comparación a criterios de evaluación. |
| 188–189 | Describe pruebas estándar y específicas de cada carga, línea base, escalabilidad y medidas de cómputo, memoria y E/S. | Tomamos el mismo motor con un trabajador como referencia y mantenemos fija la entrada. |
| 190–191 | Compara entornos y presenta un cálculo ilustrativo de aceleración con tiempos de 100 y 10 horas. | El ejemplo explica la razón de tiempos. Aquí el cociente usa las medianas medidas para cada número de hilos. |
| 208–209 | En sus conclusiones destaca flexibilidad y escalabilidad y advierte sobre latencia, ancho de banda, variabilidad y competencia por recursos. | La contención de E/S es una hipótesis posible. Los tiempos por sí solos no la aíslan. |

El artículo no demuestra una aceleración concreta de INDEX o PACK. El formato binario, la cola persistente y la estrategia de publicación provienen de los contratos del equipo.
