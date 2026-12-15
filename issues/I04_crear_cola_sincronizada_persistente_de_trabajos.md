# [I04] Crear cola sincronizada persistente de trabajos

**Responsable previsto:** Ángel.  
**Etiquetas previstas:** `mod:queue`.  
**Dependencias:** Depende de I01.  
**Estado inicial:** por hacer.

## Alcance

Implementar cabecera de cola 32 bytes, descriptores fijos 64 bytes; PENDING/RUNNING/DONE/FAILED, exclusión con synchronized/wait/notifyAll, I/O RAF.

## Criterios de aceptación

Tests de encolado/reserva/ack/restart/duplicados; salida controlada; sin BlockingQueue.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
