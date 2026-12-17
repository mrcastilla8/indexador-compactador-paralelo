# Concurrencia, cola persistente y recuperación

## Mecanismo acordado

- Cola interna de descriptores en disco `tasks.queue` (cabecera 32 bytes; entradas 64 bytes). No usar una cola en RAM que represente todos los trabajos.
- Coordinación con `synchronized`, `wait()` y `notifyAll()` en una sección crítica breve. **No esperar bloqueando el monitor mientras se hace I/O pesado**; las tareas se reservan y su estado se persiste de forma coordinada.
- Hilos explícitos `new Thread(...)` y `join()` antes de publicar resultados. Cada hilo abre y cierra su propio `RandomAccessFile`.
- Serial = un worker con idéntico algoritmo de datos; paralelo = 2, 4 u 8 workers, sin usar dos motores con semántica distinta.
- Control de máxima concurrencia por repositorio: 1 job mutador a la vez (`INDEX`, `PACK`, `ELIMINAR`, `IMPORTAR`). Búsquedas esperan mientras se modifica.
- Cada tarea con offset `startOffset` inclusivo, `endOffset` exclusivo; los límites se obtienen por un recorrido RAF previo y se alinean a registros reales.

## Máquina de estados

```text
PENDING --(reservar y sincronizar)--> RUNNING --(verificar salida)--> DONE
                                        |--(error y persistir)-----> FAILED
Inicio de proceso: RUNNING antigua -> PENDING tras invalidar parcial propio
```

Las tareas por `parentJobId` no pueden publicarse parcialmente. Ante fallo de cualquier segmento del job, la generación no se publica; el trabajo global falla. Documentar si se ofrece reintento manual. No procesar indefinidamente una tarea defectuosa.

## Exclusión de archivos

- Escribir en archivos `.part` disjuntos, nunca varios `RandomAccessFile` sobre el mismo temporal para escritura.
- Índices de salida se fusionan tras `join`, luego se revisa su integridad.
- `ELIMINAR` cambia byte de estado de un registro e inmediatamente obliga a validar sus contadores. Las búsquedas posteriores verifican el estado in situ.
- Una lectura no mantiene referencias a un archivo viejo después de sustituir una generación sin contabilizar sus lectores. Restricción v1: la aplicación bloquea búsquedas durante mutación/publicación.

## Publicación / recuperación

1. Generar todo en `tmp/`/nueva generación con nombres únicos sin tocar el manifiesto activo.
2. Forzar/sincronizar datos y cerrar archivos; validar conteos, longitudes y cada `.idx` contra el `.dat` generado.
3. Escribir `CURRENT.tmp`, sincronizar y reemplazar `CURRENT` de forma atómica (`Files.move` solo para este paso).
4. Reiniciar: verificar `CURRENT`, ignorar temporales sin referencia, reponer RUNNING a PENDING y limpiar parciales inválidos.
5. Si `ATOMIC_MOVE` no está disponible, **no asumir que el commit es seguro** y no reemplazar sin protocolo alternativo aprobado.

## Ensayos obligatorios

- Simular interrupción durante indexación, compactación y cambio de estado de tarea.
- Simular error de lectura/truncado. Nada de `catch` vacío o `System.exit(0)` ante corrupción.
- Detectar deadlocks bajo mezcla de búsquedas, ELIMINAR, INDEX y PACK: deben esperar/serializarse sin corrupción.
- Confirmar que el programa termina limpiamente tras solicitar cierre y `join()`.

## Recuperación integrada

La consola conserva la última cola por repositorio. Antes de encolar sincroniza `tasks.meta` con generación DAT, generación IDX, SHA-256 del DAT de entrada, tipo y número de hilos. Un trabajo nuevo reemplaza la cola anterior después de cerrar los trabajadores. Los descriptores conservan los 64 bytes de v1.

Al reiniciar, primero se recupera CURRENT. Solo una firma vigente permite abrir la cola para reintento. Si coincide, ColaTareas limpia los parciales RUNNING y los devuelve a PENDING. Si quedan pendientes se vuelve a particionar el trabajo completo con los mismos parámetros. Así se descartan incluso las salidas DONE de aquel intento. Una publicación incrementa la generación de índice y una baja cambia el hash. En ambos casos la cola anterior queda sin efecto. La cola corrupta con firma vigente bloquea la apertura y se informa el error.

Una caída con todas las tareas terminadas pero antes de publicar requiere volver a pedir INDEX o PACK. Una primera carga sin CURRENT requiere repetir IMPORTAR. Las generaciones y mapas huérfanos se dejan fuera de la publicación y se eligen números libres. Mantener un solo proceso y una sola instancia de Repositorio por directorio. No retirar archivos mientras haya lectores.
