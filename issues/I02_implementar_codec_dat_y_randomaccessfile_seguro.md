# [I02] Implementar codec DAT y RandomAccessFile seguro

**Responsable previsto:** Brickzon.  
**Etiquetas previstas:** `mod:storage`.  
**Dependencias:** Depende de I01.  
**Estado inicial:** por hacer.

## Alcance

Construir cabecera 64 bytes, registros variables, validaciones big-endian/ASCII/UTF-8 y lectura por offset real con RAF propio por hilo.

## Criterios de aceptación

Pruebas extremos, longitudes, EOF, estados e integridad; memoria constante sin cargar dataset.

## Reglas y evidencia

Leer `AGENTS.md` y contratos técnicos; cambios limitados al dominio de la persona responsable, PR separado y revisión independiente. En el PR detallar archivos, comandos de compilación/test, resultados reales, bytes/offsets, riesgos y bloqueos. No cerrar hasta verificar lo anterior.
