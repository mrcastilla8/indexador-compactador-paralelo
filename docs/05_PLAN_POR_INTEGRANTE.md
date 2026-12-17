# Plan de trabajo cerrado: cinco responsables y entregables separables

## Marco — coordinación, contratos, CLI y rendimiento (`@mrcastilla8`)

**Propietario:** `contracts/`, `app/`, `benchmark/`, `src/test/.../integration/`, documentación de arquitectura y exposición.

**Entrega:** tipos compartidos versionados; CLI navegable con IMPORTAR, INDEX, BUSCAR, ELIMINAR, PACK, ESTADO y BENCHMARK; integración; comparación serial/paralela con mismo dataset, CSV, mediana de 3 ejecuciones, speedup/eficiencia y guion con evidencia. **No reemplazar implementación de otros integrantes.**

**Tests:** ciclo completo, reproducción por SHA-256 del XLSX, tabla con H={1,2,4,8}, pruebas de límites y cierre limpio. **Depende de:** códec y motores estables. **Revisor de código:** un dueño de otro módulo.

## Poma — índices y búsquedas (`@GabrielPGu`)

**Propietario:** `index/`, pruebas específicas. Entregar índices ID/fecha/SKU persistentes de entradas 16/24/48 bytes, merge sort externo, búsqueda binaria y verificación de eliminados. Debe exponer reconstrucción sobre nuevo `.dat` para PACK, sin tocar `CURRENT`.

**Tests:** ordenamiento correcto incluso con SKUs repetidos; cientos de miles de registros sin RAM proporcional; generación de `.idx` exactamente verificable; búsquedas exactas/rangos. **Depende de:** Brickzon para códec y Marco para firmas; coordina con Aldana.

## Brickzon — datos y acceso directo (`@MarcosBasualdoAle`, identificación a validar)

**Propietario:** `storage/`, pruebas de formato. Crear códec de cabecera 64 bytes, registro variable 36+Lsku+Lcliente bytes, RAF lectura/escritura por offset, tombstone y generador de 100 mil / millón con semilla. Sin almacenar el dataset completo en RAM.

**Tests:** big-endian, UTF-8 multibyte, estado, EOF, cabeceras corruptas, límites 1/32 bytes SKU y 1/255 bytes cliente; validar tamaños exactos.

## Ángel — sincronización y workers (`@luisdem01`)

**Propietario:** `queue/` y pruebas, coordinación concurrente. Crear `tasks.queue` de descriptor fijo 64 bytes, productor/consumidores con `Thread`, `synchronized`, `wait`/`notifyAll`, reparto por rangos, workers 1/2/4/8, estados, reanudación y `join`.

**Tests:** ausencia de duplicados/lost tasks, concurrencia reproducible, cierre, interrupción, reanudación, no ejecución simultánea de trabajos incompatibles. **Depende de:** contratos de Marco y adaptadores `INDEX`/`PACK`.

## Aldana — compactación, generaciones y recuperación (`@davidAC322`)

**Propietario:** `pack/`, `recovery/`, pruebas específicas. Crear compactación de activos por particiones, concatenación determinista, recálculo de offsets, creación de nueva generación e invocación a Poma para reconstruir índices; publicación segura de `CURRENT` y recuperación tras fallo.

**Tests:** 20% eliminados, DAT de salida menor, cero tombstones, igualdad de IDs activos antes/después, índices sin offsets obsoletos, fallo antes de swap atómico. **Depende de:** Brickzon y Poma; coordina exclusión con Ángel.

## Orden de hitos (sin fechas inventadas)

- **H0** Marco define API y baseline documental. Todos tienen acceso GitHub confirmado/invitaciones verificadas.
- **H1** Brickzon entrega códec/generador; Ángel cola y mocks de workers. Trabajos en paralelo por ramas separadas.
- **H2** Poma entrega indexación/búsqueda; Aldana PACK + manifiesto, coordinados por contrato.
- **H3** Ángel conecta workers reales, Marco integra CLI y tests E2E.
- **H4** Benchmark, fallos, paper verificado, presentación, checklist de entrega.

## Definition of Done común

Tests PASS reproducibles; binarios alineados; no dataset masivo en RAM; archivo propio de test; evidencias en PR; revisión por persona diferente recomendada, sin aprobación obligatoria para merge; cada colaborador con escritura puede fusionar su propio PR; sin cambios fuera de propiedad; resultados medidos, no simulados.
