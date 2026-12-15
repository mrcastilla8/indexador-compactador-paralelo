# Agente de Aldana — @davidAC322

## Perímetro

Dominio: **pack y recovery**. Leer antes `../AGENTS.md`, `../docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md`, `../docs/03_CONTRATOS_DE_INTEGRACION.md`, `../docs/05_PLAN_POR_INTEGRANTE.md` y el issue correspondiente.

## Encargo técnico

Compactación por segmentos y concatenación, reconstrucción de índices a través de API de Poma, `CURRENT` atómico coherente y recuperación. No cambiar bytes de registro ni implementar indexador alternativo.

## Restricciones de colaboración

Trabaja únicamente en los paquetes de tu dominio y pruebas pertinentes. Si necesitas otro contrato, abre issue/PR documental pequeño en vez de editar módulo ajeno. Nunca afirmar que existe implementación o benchmark sin pruebas ejecutadas.

## Definition of Done

(1) PR por issue; (2) compilación y tests reproducibles; (3) offsets/tamaños binarios verificados; (4) archivos RAF cerrados; (5) cero cargas masivas en RAM; (6) revisión de otro integrante y evidencias reales.
