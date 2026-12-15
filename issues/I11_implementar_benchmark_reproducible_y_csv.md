# [I11] Implementar benchmark reproducible y CSV

**Responsable previsto:** Marco.  
**Etiquetas previstas:** `mod:integracion;tipo:test`.  
**Dependencias:** Depende de I10.  
**Estado inicial:** por hacer.

## Alcance

Con 1,2,4,8 hilos medir INDEX y PACK por separado usando snapshots idénticos, 3 repeticiones, mediana, speedup/eficiencia.

## Criterios de aceptación

CSV real, resultados serial/paralelo equivalentes y tabla honesta con hardware y tiempos.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
