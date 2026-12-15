# [I10] Integrar CLI con ciclo completo y cola

**Responsable previsto:** Marco.  
**Etiquetas previstas:** `mod:integracion`.  
**Dependencias:** Depende de I05, I07 e I09.  
**Estado inicial:** por hacer.

## Alcance

Implementar GENERAR, INDEX, BUSCAR, ELIMINAR, PACK, ESTADO, BENCHMARK e interacción con job queue.

## Criterios de aceptación

Demo E2E sobre datos reales en disco; errores legibles; nada de mock en operación final.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
