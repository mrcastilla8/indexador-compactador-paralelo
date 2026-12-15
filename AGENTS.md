# AGENTS.md — reglas vinculantes de agentes para este repositorio

## Prioridad y estado

1. `docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md` = fuente de verdad para offsets, bytes, índices y cola.
2. `docs/03_CONTRATOS_DE_INTEGRACION.md` = interfaces y estructura del código; no contradice la especificación binaria.
3. `docs/05_PLAN_POR_INTEGRANTE.md` y `agents/*.md` = responsabilidades y perímetro de archivos.
4. El README y los prompts ayudan al proceso, no sustituyen contratos.

Si detectas una contradicción, **no improvises** ni cambies el formato. Abre un issue `contrato:` y un PR documental mínimo de resolución. En el primer bootstrap no implementar lógica de negocio.

## Restricciones no negociables

- Java 21, solo biblioteca estándar; acceso a datos/índices/tareas por disco usando `RandomAccessFile`.
- Para concurrencia usar `Thread` explícitos; `synchronized`, `wait` y `notifyAll`; `join` e interrupciones controladas. No introducir `ExecutorService`, `BlockingQueue` ni librerías de mensajería al núcleo. La práctica `SynchronizedQueue.java` es **referencia conceptual**, no código de copia directa.
- Prohibido cargar dataset, índices completos o todos los trabajos en RAM; buffers máximo 64 KiB por trabajador y pocos descriptores escalares.
- No bases de datos, HTTP, microservicios, nube, GUI web, Maven/Gradle con dependencias externas. No generar `.class`, binarios de datos, resultados ni secretos en Git.
- Cada trabajador debe usar su propio `RandomAccessFile`, nunca compartir un cursor mutable.
- La operación `INDEX` y `PACK` se ejecuta por segmentos alineados a registros. No publicar resultados incompletos.
- `CURRENT` se cambia solo tras materializar y validar todos los artefactos de una generación; limpieza de generaciones antiguas solo sin lectores activos.

## Trabajo con Codex / otros agentes

- Leer `AGENTS.md`, el contrato técnico, el plan del responsable y el issue antes de tocar código.
- Modificar únicamente el dominio asignado, tests del mismo y la documentación relacionada. Para un archivo de otro dominio, solicitar un contrato o PR separado.
- No asignar contribuciones de un integrante a otro ni crear PRs simulando autores.
- Cada PR: objetivo, archivos tocados, pruebas ejecutadas (comandos y salidas), evidencia de I/O en disco, riesgos, criterios de aceptación y asunto relacionado.
- Nombres de ramas, commits, issues y PRs en español. Convención `trabajo/<responsable>/<tema>`.
- No hacer merge automático de trabajo sustantivo de otros integrantes. Marco coordina revisiones, no reemplaza la autoría.
- No usar métricas inventadas; benchmarks deben incluir hardware, dataset, mediciones, repeticiones y CSV.

## Bloqueos

Reportar de forma verificable: acción, error, archivo/ruta, consecuencia y próximo paso. No afirmar que invitaciones están aceptadas si solo están pendientes; no atribuir contenido específico al paper HAL sin leerlo.

## Prácticas originales del profesor

Antes de implementar un módulo, consultar las prácticas originales relevantes en `referencias/profesor/`; aprovechar su estilo y métodos cuando sean aplicables, adaptándolos al formato variable y restricciones del proyecto. No compilar ni ejecutar las prácticas como parte de la aplicación. Son referencias documentales, quedan fuera de `src/` y no se trasladan a los paquetes del producto. Cada integrante debe atender también las advertencias de su `README.md` y los contratos vigentes.

- Marco: revisar `PP_Library.java` como dependencia de ejemplos y orientar la integración solo por los contratos del proyecto.
- Poma: consultar `DataIndex.java` y `PP_Library.java`; adaptar ideas de acceso/indexación al formato variable y al ordenamiento externo requerido.
- Brickzon: consultar `Create_RAF.java` y `SO_Tools.java`; adaptar el uso de RAF al formato variable y a un cursor por trabajador.
- Ángel: consultar `SynchronizedQueue.java`, `MultiThreading_UbiGeo_1.java` y `PP_Library.java`; usar solo ideas aplicables y respetar la cola propia y los `Thread` explícitos.
- Aldana: consultar `SO_Tools.java` para ideas de acceso físico, verificando siempre offsets y reglas de publicación definidos en los contratos.
