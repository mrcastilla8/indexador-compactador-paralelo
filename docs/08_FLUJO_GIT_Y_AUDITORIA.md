# Flujo Git, agentes, revisión y seguridad

## Ramas y autoridad

- `main` es rama estable; prohibido desarrollar directamente en ella después del bootstrap.
- Rama: `trabajo/castilla/contrato-v1`, `trabajo/poma/indexadores`, `trabajo/basualdo/codec-dat`, `trabajo/angel/cola`, `trabajo/aldana/pack` (ejemplos, no crear todas en bootstrap).
- Commit/PR en español (`feat(index): ...`, `fix(pack): ...`, `docs: ...`).
- Cada PR debe referenciar issue. Solicitar revisión al propietario del contrato afectado + Marco o responsable alternativo. No autoaprobar PR.
- `CODEOWNERS` ayuda pero no sustituye revisión; puede no activarse hasta que la invitación sea aceptada.

## Auditoría por agentes

Antes de modificar: leer el issue, el `AGENTS.md`, el `agents/<dueño>.md` y el contrato. Antes de abrir PR: compilar, correr tests, leer diff, registrar consumo de memoria y restricciones. Para auditorías, reportar archivo/línea, nivel P0/P1/P2, causa, solución concreta y verificación; revisar fallos de concurrencia y corrupción como P0.

## Reglas de integración

1. API compartida cambia solo con PR documental y aceptación explícita.
2. Un integrante no implementa silenciosamente el área de otro para pasar CI.
3. No se hace merge con CI rojo o pruebas faltantes; excepciones documentales motivadas mediante issue.
4. Protección de rama: intentar exigir PR y al menos una revisión, sin impedir que el propietario termine bootstrap. Si API o plan no lo permiten, registrar bloqueo en el informe final.
5. No usar `gh api` para borrar archivos, colaboradores o repositorios existentes; la creación inicial ocurre en nombre de `mrcastilla8`.

## GitHub en el bootstrap

La automatización de repositorio e invitaciones se hará mediante `git`/`gh` desde la sesión del usuario autenticado. El conector se usó únicamente para **leer** el repositorio anterior. Confirmar `gh auth status` antes de escrituras. Verificar cada write por lectura. No publicar correo personal en documentación innecesariamente.
