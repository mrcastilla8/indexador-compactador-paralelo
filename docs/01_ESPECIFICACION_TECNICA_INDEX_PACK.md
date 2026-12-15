# Especificación técnica v1.0 — INDEX / PACK sobre disco

**Estado:** decisiones propuestas cerradas para iniciar desarrollo.  
**Contexto:** trabajo de Programación Concurrente y Paralela.  
**Objetivo:** construir un indexador y compactador de archivos con cola sincronizada interna, I/O en disco mediante `RandomAccessFile` y paralelismo con hilos explícitos `Thread`.

## 1. Restricciones no negociables

1. Java 21; sin base de datos, nube, microservicios, frameworks ni bibliotecas externas.
2. Los **datos masivos, índices, resultados intermedios y estados de tareas** residen en archivos locales. No se carga el dataset completo a RAM.
3. I/O de datos e índices con `RandomAccessFile` (`seek`, `readFully`, `write*`). Se permite `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)` **únicamente para publicar de manera atómica el manifiesto**, una operación del sistema de archivos y no una base de datos.
4. Memoria de trabajo acotada: máximo **64 KiB de buffers por trabajador** más contadores y un número fijo de descriptores. Hasta 8 trabajadores; cada uno abre sus propios `RandomAccessFile`.
5. Sin `ArrayList`, `HashMap`, estructuras de datos masivos en RAM ni dependencias externas. Los índices se ordenan mediante **merge sort externo sobre archivos temporales**.
6. `INDEX()` y `PACK()` son operaciones independientes y medibles, pero la cola pertenece a la misma aplicación; solo una operación modificadora por repositorio a la vez. Dentro de cada operación se paralelizan segmentos independientes.

## 2. Caso de aplicación y semántica

Repositorio de **líneas de venta comerciales** con datos sintéticos reproducibles. Cada registro representa una línea de venta, identificada de forma única por `ventaLineaId` (long). Campos: fecha, cantidad, total en centavos, SKU y nombre/código descriptivo del cliente. No se requiere información personal real.

Se ofrecen `GENERAR`, `INDEX`, `BUSCAR_ID`, `BUSCAR_SKU`, `BUSCAR_FECHA`, `ELIMINAR`, `PACK`, `ESTADO`, `BENCHMARK` y `SALIR`. La generación puede crear 100 000 y 1 000 000 de registros directamente en disco, con semilla fija configurable.

## 3. Formato exacto del archivo `.dat`

**Convenciones:** todos los enteros son **big-endian**, como los métodos primitivos de `RandomAccessFile`; offsets medidos en **bytes desde el inicio del archivo**; strings en UTF-8 salvo el SKU, restringido a ASCII. No usar `writeUTF`, por su codificación y límite particulares.

### 3.1 Cabecera del archivo — 64 bytes

| Offset | Tamaño | Tipo | Contenido |
|---|---:|---|---|
| 0 | 8 | ASCII | `LSDFDAT1` |
| 8 | 4 | int | versión = 1 |
| 12 | 4 | int | tamaño de cabecera = 64 |
| 16 | 8 | long | generación del archivo de datos (>=1) |
| 24 | 8 | long | total de registros físicos |
| 32 | 8 | long | registros activos |
| 40 | 8 | long | registros eliminados lógicamente |
| 48 | 16 | bytes | reservado = cero |

**Invariante:** `total = activos + eliminados`. La cabecera se revalida frente al recorrido de registros al abrir, y se repara mediante un escaneo si hay contadores inconsistentes tras un corte de energía.

### 3.2 Registro variable — 36 + Lsku + Lcliente bytes

| Offset relativo al inicio del registro | Tamaño | Tipo | Contenido |
|---|---:|---|---|
| +0 | 4 | int | `recordBytes` (incluye estos 4 bytes y todo el registro) |
| +4 | 1 | byte | estado: `0=ACTIVO`, `1=ELIMINADO` |
| +5 | 8 | long | `ventaLineaId` (>0, único) |
| +13 | 8 | long | `fechaEpochMillis` (UTC) |
| +21 | 4 | int | `cantidad` (>0) |
| +25 | 8 | long | `totalCentavos` (>=0; no usar `double` para dinero) |
| +33 | 1 | unsigned byte | `Lsku` (1..32) |
| +34 | Lsku | ASCII | SKU, caracteres `[A-Z0-9-]` |
| +34+Lsku | 2 | unsigned short | `Lcliente` en **bytes UTF-8** (1..255) |
| +36+Lsku | Lcliente | UTF-8 | nombre o etiqueta de cliente |

**Rango de longitud:** 38..323 bytes, según las longitudes mínimas y máximas definidas. Cada nuevo registro comienza exactamente donde acaba el anterior: `siguienteOffset = offset + recordBytes`. El primer registro comienza en el byte 64. Un `recordBytes` inválido o que supere el final del archivo indica corrupción y detiene el trabajo.

Ejemplo de registro de tamaño 70 bytes: `Lsku=15`, `Lcliente=19`, por lo que `36+15+19=70`.

## 4. Formato exacto de índices persistentes `.idx`

Cada índice comienza con una **cabecera de 32 bytes**:

| Offset | Tamaño | Tipo | Contenido |
|---|---:|---|---|
| 0 | 8 | ASCII | magia según índice (`IDXID001`, `IDXFE001`, `IDXSK001`) |
| 8 | 4 | int | versión = 1 |
| 12 | 4 | int | bytes por entrada: 16, 24 o 48 |
| 16 | 8 | long | generación de `.dat` al que apunta |
| 24 | 8 | long | número de entradas del índice |

### Índice primario por ID (`ventas-iNNNN-id.idx`): 16 bytes/entrada

`[long ventaLineaId (8)] [long offsetRegistroDAT (8)]`

Orden ascendente por ID; **IDs duplicados generan error** al construir o cargar, no se sobrescriben silenciosamente.

### Índice secundario por fecha (`ventas-iNNNN-fecha.idx`): 24 bytes/entrada

`[long fechaEpochMillis (8)] [long ventaLineaId (8)] [long offsetRegistroDAT (8)]`

Orden ascendente por `(fecha, ID)`; permite búsquedas por fecha exacta y por intervalo.

### Índice secundario por SKU (`ventas-iNNNN-sku.idx`): 48 bytes/entrada

`[ASCII SKU en 32 bytes, relleno con ceros (32)] [long ventaLineaId (8)] [long offsetRegistroDAT (8)]`

Orden ascendente lexicográfico por los 32 bytes de SKU sin signo y luego por ID. El relleno con byte `0x00` hace que una clave prefijo aparezca antes de su extensión. No guardar el carácter `'0'` como relleno. El índice incluye múltiples ventas del mismo SKU.

**Nota:** los índices se construyen solo con registros activos en el momento de INDEX. Si luego se marca un registro como eliminado, la búsqueda verifica siempre el estado del registro en `.dat` antes de devolverlo; por tanto, una entrada histórica no permite mostrar datos eliminados. `PACK` recrea todos los índices y elimina esas entradas.

## 5. Acceso y algoritmos

- **Lectura de `.dat`:** comenzar en offset 64, leer `recordBytes`, validar, procesar y avanzar exactamente `recordBytes` (nunca usar `i * W` para longitud variable).
- **`INDEX()`:** un recorrido de `.dat` obtiene los límites de segmentos alineados a registros. Los trabajadores leen segmentos disjuntos y generan archivos temporales de entradas para los tres índices; cada segmento se ordena mediante merge sort externo en disco. Se fusionan archivos ordenados en orden determinista y se generan los índices finales; se rechazan IDs duplicados. No cargar todas las claves en RAM.
- **`BUSCAR_ID`:** búsqueda binaria en `.idx` usando `seek(32 + posicion * 16)`, seguida de un único `seek` al `.dat` para comprobar estado e ID. Complejidad lógica `O(log N)` accesos al índice más lectura de registro.
- **`BUSCAR_FECHA` y `BUSCAR_SKU`:** búsqueda binaria del límite inferior y recorrido contiguo del rango de claves coincidentes, verificando estado y contenido del registro. Complejidad `O(log N + K)` por K coincidencias.
- **`ELIMINAR`:** buscar ID, comprobar activo y escribir **solo el byte de estado** en `offset + 4`; actualizar cabecera bajo exclusión mutua y sincronizar. No modificar tamaños ni desplazar registros. No se reutilizan identificadores de líneas de venta.
- **`PACK()`:** los trabajadores leen segmentos originales y escriben solo registros activos en archivos `.part` exclusivos, respetando el orden original de cada segmento. El coordinador concatena partes en orden y crea una **nueva generación de `.dat`** con todos los estados `ACTIVO`, `eliminados=0`, y reconstruye los tres índices con sus offsets nuevos. Se publican juntos mediante el manifiesto.
- **Orden serial:** mismas reglas y mismo algoritmo que la versión paralela, con un solo trabajador; usar los mismos datos para verificar equivalencia de resultados.

## 6. Versiones, consistencia y recuperación

Directorio base: `repositorio-ventas/`.

Archivos visibles: `ventas-d0001.dat`, `ventas-i0001-id.idx`, `ventas-i0001-fecha.idx`, `ventas-i0001-sku.idx`, `CURRENT`, `tasks.queue`, y subdirectorio `tmp/`.

`CURRENT` es un manifiesto de texto ASCII de versión 1 que apunta a **un conjunto coherente** (generación de datos e índice), por ejemplo:

```text
magic=LSDFMAN1
dataGeneration=1
indexGeneration=1
data=ventas-d0001.dat
indexId=ventas-i0001-id.idx
indexFecha=ventas-i0001-fecha.idx
indexSku=ventas-i0001-sku.idx
```

Cada `INDEX` crea una nueva generación de archivos de índice (referidos al `.dat` actual). Cada `PACK` crea nueva generación **tanto** de `.dat` como de índices. Se escriben primero todos los archivos temporales y se cierran/sincronizan; solo entonces se escribe `CURRENT.tmp` y se sustituye `CURRENT` con `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)` en el mismo sistema de archivos. Si el filesystem no permite reemplazo atómico, no se publica y se informa error. El manifiesto previo y sus archivos quedan intactos hasta comprobar el nuevo conjunto. Eliminar archivos antiguos solo después de confirmar que ningún lector los usa.

Una operación `ELIMINAR` modifica el `.dat` actual **in situ** bajo bloqueo exclusivo; un corte entre cambiar estado y actualizar contadores se recupera recalculando contadores al abrir. No se permite lectura concurrente sobre el mismo repositorio durante esa escritura.

Tras un fallo antes de publicar `CURRENT`, los `.tmp` o nuevas generaciones no referenciadas se ignoran y pueden limpiarse. No se consideran datos comprometidos hasta aparecer en el manifiesto válido.

## 7. Cola sincronizada propia y trabajadores

La cola contiene **descriptores de trabajos**, nunca los datos masivos. Persistencia en `tasks.queue` mediante `RandomAccessFile`, coordinación de hilos mediante `synchronized`, `wait()` y `notifyAll()`; los hilos deben terminar con `join()` y manejar correctamente interrupciones. Los `Thread` se crean explícitamente; sin `ExecutorService` ni `BlockingQueue` para el núcleo.

**Cabecera de cola:** 32 bytes: `[8 bytes ASCII LSDFQUE1][int version=1][int entryBytes=64][long nextTaskId][long entryCount]`.

**Entrada fija de 64 bytes:**

| Campo | Tamaño |
|---|---:|
| `taskId` | long / 8 |
| `parentJobId` | long / 8 |
| `type` (`1=INDEX`,`2=PACK`) | byte / 1 |
| `state` (`0=PENDING`,`1=RUNNING`,`2=DONE`,`3=FAILED`) | byte / 1 |
| `partNumber` | short / 2 |
| `startOffset` (inclusivo) | long / 8 |
| `endOffset` (exclusivo) | long / 8 |
| `attempt` | int / 4 |
| `reserved` (=0) | int / 4 |
| `outputBytes` | long / 8 |
| `outputRecords` | long / 8 |
| `errorCode` | int / 4 |

**Total:** 64 bytes. La posición de la entrada `i` es `32 + i * 64`. En cada adquisición se marca `RUNNING` y se sincroniza el estado; en arranque se reponen como `PENDING` las tareas que quedaron `RUNNING`, borrando el parcial incompleto antes de reintentarlas. El encabezado se reconstruye usando el tamaño de archivo si quedó desactualizado. Las salidas de una tarea se escriben a nombres temporales únicos y se validan antes de marcar `DONE`.

**Regla de exclusión:** máximo una operación global `INDEX` o `PACK` por repositorio. Sus tareas/segmentos se procesan en paralelo. No se ejecuta `PACK` simultáneamente con `INDEX`, `ELIMINAR` o búsquedas sobre ese mismo repositorio; las solicitudes incompatibles esperan en cola.

## 8. Validación y rendimiento

1. Dataset reproducible con 100 000 y 1 000 000 líneas de venta; eliminación de 20% usando IDs deterministas.
2. Pruebas de `recordBytes`, límites, UTF-8, SKU 1 y 32 bytes, nombres de 1 y 255 bytes, números big-endian, EOF y cabeceras inválidas.
3. Verificar que todas las consultas producen las mismas respuestas con 1, 2, 4 y 8 hilos; no devolver eliminados.
4. Para `PACK`, verificar los IDs activos antes/después, cero tombstones después y que el `.dat` nuevo sea más pequeño cuando existan registros eliminados; verificar los offsets de índices.
5. Interrumpir voluntariamente un `PACK` antes de actualizar `CURRENT`; comprobar que el repositorio anterior sigue siendo consultable tras reiniciar.
6. Medir por separado `INDEX` y `PACK`: tiempos con `System.nanoTime()`, tres ejecuciones por configuración y reportar mediana; comparar copias equivalentes del mismo dataset. Medir `speedup=T1/Tp` y `eficiencia=speedup/p` sin prometer speedup positivo en cargas limitadas por I/O.
7. Presentación: explicar acceso directo y por qué `DataIndex.java` del profesor usa `i*W` y ordenamiento cuadrático para registros fijos, mientras esta versión requiere offsets reales y ordenamiento externo; mostrar vínculo de cola con `SynchronizedQueue.java` sin copiar su trabajador único ni su espera sin cierre.

## 9. Fuera de alcance de la v1

Base de datos, servicios distribuidos, GUI web, compresión de contenido, replicación de archivos entre máquinas, índices B-tree incrementales, inserciones online durante `INDEX` y acceso concurrente de múltiples procesos distintos a los mismos archivos. Se permiten nuevas generaciones mediante `GENERAR`/carga y búsquedas, pero no modificación incremental arbitraria mientras se ejecuta un trabajo.

## 10. Criterio final de aceptación

El sistema se considera listo cuando **genera datos en disco, INDEX produce índices persistentes correctos, BUSCAR funciona, ELIMINAR marca lógicamente, PACK recupera espacio y reconstruye índices, la cola sincroniza tareas en disco y los benchmarks seriales/paralelos son repetibles**. Todo con Java estándar, `RandomAccessFile`, `Thread` explícitos y memoria acotada.

> Referencias de prácticas revisadas: `DataIndex.java`, `SynchronizedQueue.java`, `Create_RAF.java`, `SO_Tools.java` y `MultiThreading_UbiGeo_1.java` del Drive compartido. El paper HAL `hal-04686419v1` queda **pendiente de lectura verificable** antes de atribuirle métodos, conclusiones o métricas específicos.
