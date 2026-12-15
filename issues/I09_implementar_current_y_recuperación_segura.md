# [I09] Implementar CURRENT y recuperación segura

**Responsable previsto:** Aldana.  
**Etiquetas previstas:** `mod:pack;tipo:test`.  
**Dependencias:** Depende de I08 e I06.  
**Estado inicial:** por hacer.

## Alcance

Reconstruir tres índices invocando API de Poma; validar conjunto y publicar manifiesto atómico; recuperar cortes.

## Criterios de aceptación

No punteros obsoletos; tras falla pre-commit CURRENT previo intacto; reapertura confiable.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
