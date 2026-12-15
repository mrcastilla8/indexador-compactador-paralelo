# [I08] Implementar PACK por segmentos en disco

**Responsable previsto:** Aldana.  
**Etiquetas previstas:** `mod:pack`.  
**Dependencias:** Depende de I01 e I02.  
**Estado inicial:** por hacer.

## Alcance

Compacción por partes independientes, salto de tombstones, concatenación en orden y nuevo DAT con offsets frescos.

## Criterios de aceptación

Bytes de salida menores tras 20% eliminados; activos idénticos; cero tombstones.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
