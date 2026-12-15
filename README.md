# Indexador y compactador paralelo de archivos — Programación Concurrente y Paralela

**Estado inicial: documentación y contratos listos; código funcional pendiente de implementación.**

Proyecto de la FISI–UNMSM que implementará `INDEX()` y `PACK()` sobre archivos persistidos en disco, con una cola sincronizada **dentro de la aplicación**. Enfoque *out-of-core*: no cargar el conjunto completo de registros en memoria.

## Restricciones

Java 21 y biblioteca estándar; `RandomAccessFile` para datos, índices y cola; `Thread` explícitos; `synchronized`, `wait()` y `notifyAll()` para coordinación. Sin SQL, frameworks, nube, servicios ni estructuras de datos masivas en RAM. Memoria de buffers de trabajo: hasta 64 KiB por trabajador; 1, 2, 4 u 8 hilos.

## Equipo y dominios

| Responsable | GitHub | Dominio |
|---|---|---|
| Marco | `@mrcastilla8` | Arquitectura y contratos, orquestación/CLI, integración y benchmark |
| Poma | `@GabrielPGu` | Índices persistentes, ordenamiento externo y búsquedas |
| Brickzon (correspondencia por verificar) | `@MarcosBasualdoAle` | Formato `.dat`, códec y generador reproducible |
| Ángel | `@luisdem01` | Cola sincronizada persistente, hilos y control de concurrencia |
| Aldana | `@davidAC322` | `PACK`, manifiesto coherente, recuperación y publicación de generaciones |

Los cinco identificadores provienen de commits del repositorio anterior: https://github.com/mrcastilla8/expo-progra-paralela. La relación Brickzon↔MarcosBasualdoAle se infiere por descarte, **no está confirmada por el nombre de la cuenta**; verificarla antes de invitar.

## Documentación primero

- [Reglas para agentes](AGENTS.md)
- [Índice de decisiones](docs/00_INDICE.md)
- [Especificación binaria principal](docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md)
- [Responsables y dependencias](docs/05_PLAN_POR_INTEGRANTE.md)
- [Backlog/Issues](docs/06_BACKLOG_E_ISSUES.md)
- [Pruebas y criterios](docs/07_PRUEBAS_Y_BENCHMARK.md)
- [Fuentes, prácticas del profesor y paper](docs/10_FUENTES_Y_REUTILIZACION.md)

## Desarrollo previsto (no ejecutable aún)

Código Java previsto bajo `src/main/java/pe/unmsm/pcp/` y pruebas autoejecutables sin JUnit en `src/test/java/pe/unmsm/pcp/` para respetar cero dependencias. El responsable de integración documentará comandos de compilación y ejecución **solo después** de incorporar el primer código compilable. Los ejemplos de clase son referencias, no módulos completos de este proyecto.

## Colaboración

`main` protegida con PR obligatorio y cero aprobaciones requeridas; cualquier colaborador con escritura puede fusionar su propio PR. Una revisión de otro integrante es recomendada, sin ser requisito de merge. No modificar contratos binarios sin PR de decisión que documente el impacto y las posiciones de Marco y los dueños afectados.
