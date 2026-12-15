# Agente de Ángel — @luisdem01

## Perímetro

Dominio: **queue y workers**. Leer antes `../AGENTS.md`, `../docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md`, `../docs/03_CONTRATOS_DE_INTEGRACION.md`, `../docs/05_PLAN_POR_INTEGRANTE.md` y el issue correspondiente.

## Encargo técnico

Cola persistente 32+64 bytes, estados PENDING/RUNNING/DONE/FAILED, `Thread` explícitos, espera `wait/notifyAll`, exclusión mutua y cierre `join`; no usar BlockingQueue ni ExecutorService. Workers en archivos de salida disjuntos.

## Restricciones de colaboración

Trabaja únicamente en los paquetes de tu dominio y pruebas pertinentes. Si necesitas otro contrato, abre issue/PR documental pequeño en vez de editar módulo ajeno. Nunca afirmar que existe implementación o benchmark sin pruebas ejecutadas.

## Definition of Done

(1) PR por issue; (2) compilación y tests reproducibles; (3) offsets/tamaños binarios verificados; (4) archivos RAF cerrados; (5) cero cargas masivas en RAM; (6) revisión de otro integrante y evidencias reales.
