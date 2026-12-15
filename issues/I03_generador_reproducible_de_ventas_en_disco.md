# [I03] Generador reproducible de ventas en disco

**Responsable previsto:** Brickzon.  
**Etiquetas previstas:** `mod:storage;tipo:test`.  
**Dependencias:** Depende de I02.  
**Estado inicial:** por hacer.

## Alcance

Generación determinista para 100 000 y 1 000 000 de registros con semilla configurable, sin acumulación en RAM.

## Criterios de aceptación

Cabecera y conteos exactos; hashes/tamaños y prueba de repetibilidad con semilla.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
