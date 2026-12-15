# [I06] Implementar INDEX con ordenamiento externo

**Responsable previsto:** Poma.  
**Etiquetas previstas:** `mod:index`.  
**Dependencias:** Depende de I01 e I02.  
**Estado inicial:** por hacer.

## Alcance

Crear tres índices .idx de 16/24/48 bytes con cabecera 32; ordenamiento externo, merge determinista, ID único y offset real.

## Criterios de aceptación

Índices persistidos ordenados y verificables; sin índices enteros en RAM; test 100k.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
