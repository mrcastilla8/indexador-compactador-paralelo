# Arquitectura de módulos — un proceso Java, disco local

```mermaid
flowchart TD
    A[CLI / orquestador — Marco] --> B[Gestor de trabajos — Ángel]
    B --> C[Trabajadores Thread 1..H — Ángel]
    C --> D[INDEX / búsqueda — Poma]
    C --> E[PACK / recuperación — Aldana]
    D --> F[Codec y RAF .dat — Brickzon]
    E --> F
    D --> G[.idx en disco]
    E --> H[Nuevas generaciones .dat + .idx]
    H --> I[CURRENT / manifiesto — Aldana]
    A --> K[Importador XLSX incremental]
    K --> F
    K --> L[Mapa de origen e informe]
    D --> M[Buscador con verificación de bajas]
    A --> J[Benchmark / equivalencia — Marco]
    J --> B
```

La cola es **un módulo interno**, no servicio separado. `INDEX` y `PACK` son jobs globales con tareas divididas en segmentos; jamás correr dos mutadores simultáneamente sobre el mismo repositorio. Es posible paralelismo *dentro* de cada job, no paralelismo destructivo entre jobs.

## Paquetes Java

| Paquete | Responsable | Responsabilidad / límite |
|---|---|---|
| `pe.unmsm.pcp.contracts` | Marco | Tipos inmutables/contratos compartidos y constantes versión 1, sin algoritmos. |
| `pe.unmsm.pcp.storage` | Brickzon | Códec de registro y acceso RAF, validación física de `.dat`, generador histórico de pruebas. |
| `pe.unmsm.pcp.index` | Poma | Índices primario/secundarios, ordenamiento externo, búsquedas. |
| `pe.unmsm.pcp.queue` | Ángel | `tasks.queue`, estados, exclusión, programación de workers y sincronización. |
| `pe.unmsm.pcp.pack` | Aldana | Segmentos compactados, concatenación y coordinación de reconstrucción de índices. |
| `pe.unmsm.pcp.recovery` | Aldana | `CURRENT`, generación, recuperación, validación antes de publicación. |
| `pe.unmsm.pcp.app` | Marco | CLI, comandos, mensajes funcionales y control de secuencia. |
| `pe.unmsm.pcp.benchmark` | Marco | Ensayos serial/paralelo, cronómetro, CSV, consistencia. |

## Flujo INDEX

1. Resolver `CURRENT` y capturar generación de entrada.
2. Barrer el `.dat` para obtener límites físicos alineados al principio/fin de registros (sin construir una lista gigante de offsets).
3. Encolar N tareas descriptoras a `tasks.queue` (32+64 bytes/entrada).
4. Trabajadores con RAF propio generan y ordenan fragmentos de 3 índices en archivos temporales.
5. Fusión externa determinista de fragmentos y validación de los 3 índices.
6. Publicar nuevos índices desde `CURRENT.tmp` con sustitución atómica de manifiesto.

## Flujo PACK

1. Con exclusión global, capturar `.dat` actual y segmentos alineados.
2. Encolar tareas de compactación; cada trabajador lee una región distinta y escribe solo activos en su `.part`.
3. Concatenar en orden físico, calcular offsets nuevos y solicitar indexación reconstruida a la API de Poma, sin formar un segundo job concurrente.
4. Validar conteos, integridad y resultados de búsqueda; publicar nueva generación `.dat` + índices coherentes.
5. Si falla, `CURRENT` antiguo no se cambia. Los temporales quedan recuperables/limpiables.

## Diseño de la demo

Mismo programa: IMPORTAR → INDEX → BUSCAR → ELIMINAR → PACK → BUSCAR → BENCHMARK. No usar dos aplicaciones separadas para la cola. Mostrar bytes físicos, no solo mensajes de consola.

El importador entrega un DAT sincronizado a Repositorio. En la primera carga, INDEX crea los tres archivos antes de que Manifiesto publique CURRENT. Buscador usa el índice y comprueba cada registro con CodecDat. En PACK se usa Compactador.prepararPack con el grupo real y se reconstruyen los índices sobre un segmento del nuevo DAT. El benchmark reutiliza la preparación de Repositorio en un directorio privado y descarta las salidas medidas tras verificarlas.
