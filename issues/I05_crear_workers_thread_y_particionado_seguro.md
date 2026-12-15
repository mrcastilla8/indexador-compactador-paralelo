# [I05] Crear workers Thread y particionado seguro

**Responsable previsto:** Ángel.  
**Etiquetas previstas:** `mod:queue;tipo:test`.  
**Dependencias:** Depende de I04 e I02.  
**Estado inicial:** por hacer.

## Alcance

Particionar por offsets alineados, crear hilos 1/2/4/8, join, cancelación, exclusión mutadores y handlers por contrato de INDEX/PACK.

## Criterios de aceptación

Sin trabajo perdido/duplicado; tests de parada y concurrencia; handles RAF aislados.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
