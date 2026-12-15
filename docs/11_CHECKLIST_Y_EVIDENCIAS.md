# Checklist de cierre y evidencias de entrega

## Repositorio y colaboración

- [ ] GitHub repo en propietario correcto y URL verificada.
- [ ] Todos los `.md`, `AGENTS.md` y `CODEOWNERS` aparecen en `main`.
- [ ] Invitaciones enviadas a cuatro usuarios exactos; distinguir PENDIENTE de ACTIVO.
- [ ] Correspondencia Brickzon/MarcosBasualdoAle validada.
- [ ] Issues y etiquetas creados, asignaciones hechas cuando GitHub lo permita.
- [ ] Protección de `main` aplicada o limitación documentada.

## Construcción

- [ ] JDK 21 en equipo demo; código compila sin dependencias externas.
- [ ] .DAT, .IDX, tasks.queue, CURRENT respetan dimensiones, endian y offsets exactos.
- [ ] No colecciones proporcionales a N ni bases de datos/servicios.
- [ ] INDEX/SEARCH/ELIMINAR/PACK con pruebas positivas y negativas.
- [ ] Cola interna persistente; workers 1/2/4/8; cierre seguro.
- [ ] Simulación de interrupción y recuperación PASS.

## Validación y exposición

- [ ] Comparativa reproducible, medianas y CSV real; sin resultados fabricados.
- [ ] Mismo dataset en serial/paralelo; mismo conjunto de registros activos después de PACK.
- [ ] Captura de resultados y salida de la aplicación funcionando de principio a fin.
- [ ] Cada integrante presenta su módulo con una evidencia real.
- [ ] Paper HAL leído y citado con título, autores y páginas verificadas.

## Reporte final para Marco

Anotar URL de repo, SHA inicial, fecha, invitaciones (aceptadas/pendientes), issues, branches, checks, últimos merges, métricas reales y bloqueos. Ningún resultado se declara PASS si no se verificó.
