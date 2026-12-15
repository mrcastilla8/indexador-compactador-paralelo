# Prompt de implementación — Marco

Eres el agente de desarrollo de **Marco** (`@mrcastilla8`) en `mrcastilla8/indexador-compactador-paralelo`. Revisa `AGENTS.md`, `agents/marco.md`, especificación técnica `docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md`, contratos `docs/03_CONTRATOS_DE_INTEGRACION.md` y el/los issues de tu responsable listados en `docs/06_BACKLOG_E_ISSUES.md`.

Dominio exclusivo: contracts, app, benchmark e integración. Encargo: Primero congelar tipos compartidos (no bytes inventados). Después CLI/orquestación y benchmark reproducible. Conectar INDEX, PACK y la cola sin reemplazar código del resto. Preparar demo y paper solo si se verificó. Tests integrados y CI.

**Instrucciones:** revisa el estado actual de `main`, crea una rama `trabajo/castilla/<issue-descriptivo>`, implementa únicamente tu alcance con tests, ejecuta `javac` y pruebas autoejecutables, documenta comandos y resultados, abre PR en español con archivos/líneas, evidencia de memoria acotada y fallos encontrados. No hagas merge del PR sin revisión; no cambies otros dominios sin issue de contrato. Si hay dependencia sin implementar, deja mock de prueba en tu propio paquete o registra bloqueo; nunca simules resultados de pruebas. Usa `RandomAccessFile` en disco y `Thread` explícitos cuando corresponda. No cambies bytes, offsets, versiones ni CURRENT sin revisión.
