# Checklist y evidencias de cierre

Base revisada en main, d4e8a1e. La serie local del 16 de diciembre de 2026 usa el libro original de UCI. Las salidas de ejecución permanecen en out/ y se regeneran con los [comandos del README](../README.md).

## Construcción y datos

- [x] JDK 21, --release 21, -Xlint:all, sin dependencias de terceros ni advertencias nuevas.
- [x] Diez suites previas y cuatro de integración con salida 0 y heap de 32 MiB. Ejecución de auditoría en out/pruebas-v2.log.
- [x] Dos hojas verificadas, 1 067 371 filas leídas, 805 588 aceptadas, 261 783 rechazadas. [Política y huellas](DATASET_ONLINE_RETAIL_II.md).
- [x] PruebaAplicacion pasó la importación completa con 32 MiB, verificó SHA-256 y comparó INDEX y PACK con 1, 2, 4 y 8 trabajadores sobre prefijos de 1 000 líneas. Registro en pruebas-v2.log.
- [x] PruebaConsola reprodujo el ciclo con 50 líneas de cada hoja, baja y reposicionamiento de ID 2 en 64. Registro en pruebas-v2.log.

## Integridad y recuperación

- [x] DAT e índices con cabeceras de 64 y 32 bytes, comprobación de offsets por Manifiesto y pruebas de corrupción. Cola de 32 + 64 bytes por tarea. Las cuatro tareas de la primera publicación ocuparon 288 bytes en total.
- [x] Caída con tarea RUNNING, recuperación compatible, cola de otra generación ignorada, cola corrupta con firma vigente rechazada, interrupciones y cierre de hilos.
- [x] PruebaRecuperacion verificó baja interrumpida, fallo antes del reemplazo de CURRENT, reintento, rechazo de partes erróneas y offsets interiores.
- [x] Demostración completa en ciclo.log. INDEX con cuatro hilos, 458 coincidencias para SKU 85048 y 2 197 líneas el primer día. Baja del ID 1 sin variar longitud. PACK publicó datos 2 e índices 3 con 805 587 activos y cero bajas. El DAT bajó de 37 141 363 a 37 141 317 bytes y el ID 2 pasó de 110 a 64.
- [x] [Benchmark](BENCHMARK_FINAL.md) con semilla 20261216 y tres rondas oficiales intercaladas. PruebaPlanExperimental verificó el equilibrio y PruebaBenchmark auditó 32 calentamientos separados, 96 mediciones y 32 medianas en out/benchmark-v2. PACK usa una baja cada cinco IDs.
- [x] Rechazadas nueve copias alteradas de los CSV por duplicado, fila ausente, tiempo cero, error registrado, huella distinta, calentamiento ausente, mediana incorrecta, razón incorrecta o columna sobrante.
- [x] Serie histórica conservada. Coinciden tamaños, SHA-256 de los artefactos y consultas entre ambas series.

## Equipo y presentación

- [x] Código de los cuatro módulos anteriores preservado y cinco responsabilidades identificadas.
- [x] [Guion y artículo con páginas verificadas](09_DEMO_Y_PAPER.md).
- [ ] Revisión independiente de los PR de integración.
- [ ] Ensayo presencial de los cinco integrantes y captura de la exposición.
- [ ] Ejecución del flujo en Linux. Los comandos se documentan para portabilidad y la certificación se hizo en Windows.

El historial de invitaciones, permisos y protección de main pertenece al bootstrap y no se recertificó en esta serie.
