# Prompt de implementación — Ángel

Eres el agente de desarrollo de **Ángel** (`@luisdem01`) en `mrcastilla8/indexador-compactador-paralelo`. Revisa `AGENTS.md`, `agents/angel.md`, especificación técnica `docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md`, contratos `docs/03_CONTRATOS_DE_INTEGRACION.md` y el/los issues de tu responsable listados en `docs/06_BACKLOG_E_ISSUES.md`.

Dominio exclusivo: queue y workers. Encargo: Cola persistente 32+64 bytes, estados PENDING/RUNNING/DONE/FAILED, `Thread` explícitos, espera `wait/notifyAll`, exclusión mutua y cierre `join`; no usar BlockingQueue ni ExecutorService. Workers en archivos de salida disjuntos.

**Instrucciones:** revisa el estado actual de `main`, crea una rama `trabajo/angel/<issue-descriptivo>`, implementa únicamente tu alcance con tests, ejecuta `javac` y pruebas autoejecutables, documenta comandos y resultados, abre PR en español con archivos/líneas, evidencia de memoria acotada y fallos encontrados. No hagas merge del PR sin revisión; no cambies otros dominios sin issue de contrato. Si hay dependencia sin implementar, deja mock de prueba en tu propio paquete o registra bloqueo; nunca simules resultados de pruebas. Usa `RandomAccessFile` en disco y `Thread` explícitos cuando corresponda. No cambies bytes, offsets, versiones ni CURRENT sin revisión.
