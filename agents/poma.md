# Agente de Poma — @GabrielPGu

## Perímetro

Dominio: **index y búsqueda**. Leer antes `../AGENTS.md`, `../docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md`, `../docs/03_CONTRATOS_DE_INTEGRACION.md`, `../docs/05_PLAN_POR_INTEGRANTE.md` y el issue correspondiente.

## Encargo técnico

Implementar índices en disco de entradas 16, 24 y 48 bytes, cabecera 32, `merge sort` externo, índice ID único, fecha/SKU con duplicados y búsquedas con verificación de tombstone. No cambiar CURRENT ni escribir codec DAT.

## Restricciones de colaboración

Trabaja únicamente en los paquetes de tu dominio y pruebas pertinentes. Si necesitas otro contrato, abre issue/PR documental pequeño en vez de editar módulo ajeno. Nunca afirmar que existe implementación o benchmark sin pruebas ejecutadas.

## Definition of Done

(1) PR por issue; (2) compilación y tests reproducibles; (3) offsets/tamaños binarios verificados; (4) archivos RAF cerrados; (5) cero cargas masivas en RAM; (6) revisión de otro integrante y evidencias reales.
