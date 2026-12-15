# Backlog inicial para crear con GitHub CLI

Los archivos de `issues/` contienen descripciones completas para `gh issue create`. El número entre corchetes es **ID interno de planificación**, no número asignado por GitHub.

| Orden | ID | Responsable | Título | Dependencia |
|---:|---|---|---|---|
| 1 | I01 | Marco | Congelar contratos, paquetes y baseline de compilación | — |
| 2 | I02 | Brickzon | Implementar DAT, RecordCodec y RAF seguro | I01 |
| 3 | I03 | Brickzon | Generador reproducible y test del millón | I02 |
| 4 | I04 | Ángel | Cola sincronizada persistente y ciclo de vida de tareas | I01 |
| 5 | I05 | Ángel | Trabajadores Thread, particionado y exclusión | I04, I02 |
| 6 | I06 | Poma | Construcción externa de 3 índices persistentes | I02, I01 |
| 7 | I07 | Poma | Búsqueda por ID, SKU y fecha con tombstones | I06 |
| 8 | I08 | Aldana | PACK por partes y concatenación determinista | I02, I01 |
| 9 | I09 | Aldana | CURRENT, swap atómico y recuperación | I08, I06 |
| 10 | I10 | Marco | CLI/orquestación y flujo completo | I05, I07, I09 |
| 11 | I11 | Marco | Benchmarks, CSV, equivalencia y memoria | I10 |
| 12 | I12 | Equipo con Marco responsable | Certificación final, paper y exposición | I11 |

**Asignación GH:** si un colaborador todavía tiene invitación pendiente y `gh issue create --assignee` falla, crear el issue sin asignación, especificar `@usuario` dentro del cuerpo y registrar la asignación como pendiente. No cambiar al responsable por otro de forma silenciosa.

## Política de issues

Cada issue debe conservar título, alcance, propietario, ruta de archivos, dependencias y criterios de aceptación del `.md`. Un PR por issue o subproblema cerrado, no macro-PR simultáneo sobre todos los módulos. No cerrar issues por documentación si el resultado funcional sigue pendiente.
