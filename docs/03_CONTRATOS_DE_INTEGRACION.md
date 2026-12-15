# Contratos de integración entre responsables

Este documento define **interfaces previstas**, no indica que las clases ya estén programadas. Los bytes exactos, offsets y tamaños siempre provienen de `01_ESPECIFICACION_TECNICA_INDEX_PACK.md`.

## Ubicación de código y pruebas

```
src/main/java/pe/unmsm/pcp/{contracts,storage,index,queue,pack,recovery,app,benchmark}/
src/test/java/pe/unmsm/pcp/{storage,index,queue,pack,recovery,app,integration,benchmark}/
```

Sin generadores de dependencia. Inicialmente, cada responsable añadirá clases Java con nombres descriptivos y `main` de pruebas autoejecutables; Marco mantendrá el punto de entrada `pe.unmsm.pcp.app.Main`.

## Modelo compartido y convenciones

- `RegistroVenta`: `long ventaLineaId`, `long fechaEpochMillis`, `int cantidad`, `long totalCentavos`, `String sku`, `String cliente`, `byte estado`. Instancia individual, no colección masiva.
- `RegistroLeido`: `RegistroVenta registro`, `long offset`, `int recordBytes`.
- `CabeceraDatos`: versión, generación, total, activos, eliminados.
- `Tarea`: `taskId`, `parentJobId`, `tipo`, `estado`, `partNumber`, `startOffset`, `endOffset`, `attempt`, contadores de salida, `errorCode`.
- Tipos y firmas finales se congelan por PR documental de Marco antes de integrar las clases; los ejemplos a continuación son la **API objetivo mínima**.

### Brickzon: contrato `RecordCodec` / `DataRepository`

```java
DataHeader readHeader(RandomAccessFile data) throws IOException;
RecordAtOffset readRecord(RandomAccessFile data, long offset) throws IOException;
long appendRecord(RandomAccessFile data, SaleRecord record) throws IOException;
void markDeleted(RandomAccessFile data, long offset) throws IOException;
long nextRecordOffset(long offset, int recordBytes);
void generate(Path target, long count, long seed) throws IOException;
```

Todas las operaciones usan la posición física real y validan UTF-8, longitud, estado, topes, contador, EOF. Una instancia RAF pertenece a un hilo; no compartir descriptores. **No crear índices ni publicar CURRENT.**

### Poma: contrato `IndexService` / `SearchService`

```java
void createSortedSegment(Path data, long start, long end, Path tempPrefix) throws IOException;
void mergeSegments(Path[] orderedParts, Path indexOutput) throws IOException;
void buildAllIndices(Path dataGeneration, Path outputDir, int workers) throws IOException;
RecordAtOffset findId(Path root, long id) throws IOException;
long findSku(Path root, String sku, RecordConsumer consumer) throws IOException;
long findDateRange(Path root, long fromMillis, long toMillis, RecordConsumer consumer) throws IOException;
```

`Path[]` limitado a 8 partes en la coordinación; no listas con 1 millón de claves. La API de compactación puede pedir `buildAllIndices` sobre el `.dat` nuevo dentro del mismo job global. Todos los archivos `.idx` tienen cabecera fija de 32 bytes y entradas de 16/24/48 bytes.

### Ángel: contrato de coordinación `JobQueue` y `Worker`

```java
long enqueueJob(byte type, long dataGeneration, int requestedWorkers) throws IOException;
void startWorkers(int workerCount) throws IOException;
void awaitJob(long jobId) throws IOException, InterruptedException;
void requestStop() throws InterruptedException;
```

La cola **persiste descriptores** en `tasks.queue`; no persiste el objeto Java completo ni cargas masivas. Límite 1/2/4/8 hilos, control de cierre, `join()`, recuperación de RUNNING a PENDING, exclusión de mutadores. Las tareas internas incluyen rangos y nombre determinista de archivos auxiliares derivados de `taskId` y `partNumber`.

### Aldana: contratos `PackService` / `ManifestManager`

```java
void packSegment(Path data, long start, long end, Path partOutput) throws IOException;
void joinParts(Path[] parts, Path finalData) throws IOException;
Manifest readCurrent(Path repository) throws IOException;
void publishValidatedGeneration(Path repository, Manifest next) throws IOException;
void recover(Path repository) throws IOException;
```

Solo este dominio publica `CURRENT`. Debe construir una generación de datos e índices completa antes de publicar. `packSegment` escribe solo activos, sin alterar los offsets de entrada. **No crear algoritmo propio de índices; reutilizar la API de Poma.**

### Marco: contrato `App` y benchmark

```java
int runCli(String[] args);
BenchmarkResult benchmark(Path repositorySnapshot, byte operation, int[] workers, int repeats);
void assertEquivalent(Path serialOutput, Path parallelOutput) throws IOException;
```

Generación, tiempo y comparación deben trabajar sobre **copias de entrada idénticas por configuración**; `PACK` no se puede comparar reutilizando un repositorio ya compactado.

## Orden de integración y criterios de bloqueo

1. Marco congela firmas compartidas y estructura de proyectos (issue 01).
2. Brickzon entrega códec y generador; Ángel puede desarrollar cola y sus tests independientes en paralelo.
3. Poma integra indexación contra el códec estable; Aldana crea PACK con la misma lectura y bloquea publicación hasta que Poma entregue reconstrucción de índices.
4. Ángel integra handlers concretos de INDEX/PACK; Marco conecta CLI y benchmarks.
5. Cambios de firma requieren PR `contrato:` revisado por todos los dominios afectados. No romper código ajeno de forma unilateral.
