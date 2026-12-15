# Bootstrap GitHub mediante `gh` (ejecutado por Codex)

## Precondiciones

- Shell local con `git`, `gh`, sesión `gh auth status` autorizada para propietario `mrcastilla8` y permisos para crear repositorios e invitar colaboradores.
- Archivo ZIP extraído conservando carpetas, con este README y `AGENTS.md` en raíz.
- El nombre objetivo es **`mrcastilla8/indexador-compactador-paralelo`**; repositorio **público** como el referente (no crear privado por accidente).
- No ejecutar desde el repositorio `expo-progra-paralela`; es solo referencia. Si el nombre objetivo ya existe, inspeccionarlo y no sobrescribir ni crear otro automáticamente.

## Secuencia (no ejecutar desde el documento de forma ciega)

```bash
gh auth status
gh api user --jq '.login'
gh repo view mrcastilla8/indexador-compactador-paralelo --json nameWithOwner  # puede fallar 404 esperado
# si NO existe:
git init -b main
git add .
git commit -m "docs: iniciar repositorio agent-first de INDEX y PACK"
gh repo create mrcastilla8/indexador-compactador-paralelo --public --source . --remote origin --push
```

Si Git ya está inicializado, no duplicar inicialización; inspeccionar `git status` y origin. Verificar `gh repo view ...` y `gh api repos/mrcastilla8/indexador-compactador-paralelo/contents/AGENTS.md`.

## Usuarios identificados del histórico de GitHub

- Poma: `GabrielPGu`
- Ángel: `luisdem01`
- Aldana: `davidAC322`
- Brickzon: **posible** `MarcosBasualdoAle` (la cuenta del quinto miembro de la anterior experiencia; verificar identidad/nombre antes de invitar).

Verificar en el referente `gh api 'repos/mrcastilla8/expo-progra-paralela/commits?per_page=100' --jq '.[] | [.author.login, .commit.author.name] | @tsv'` y `gh api users/<login>`. Si persiste ambigüedad sobre Brickzon, **no enviar esa invitación** ni asignarle issues hasta confirmar identidad con el usuario, reportar pendiente. Nunca invitar a desconocidos por aproximación. No invitar al propietario a su propio repositorio.

```bash
# Por cada username VERIFICADO, desde sesión mrcastilla8:
gh api -X PUT "repos/mrcastilla8/indexador-compactador-paralelo/collaborators/USUARIO" -f permission=push
# Verificar: colaboraciones activas y/o invitaciones pendientes
gh api "repos/mrcastilla8/indexador-compactador-paralelo/invitations" --jq '.[] | {login:.invitee.login,permissions}'
```

No asumir que 201 (invitación enviada) equivale a aceptación. Usuarios pendientes pueden no poder ser asignados a issues ni funcionar CODEOWNERS.

## Issues, etiquetas y protección

Usar `issues/*.md` para crear un issue por cada I01–I12 (`gh issue create --repo ... --title ... --body-file ...`). Configurar etiquetas disponibles o crearlas con `gh label create`. Asignar únicamente a colaboradores aceptados; en otros casos dejar usuario esperado en el cuerpo. Verificar cada issue con `gh issue view`.

Intentar protección de rama `main` mediante gh API solo **después** de completar bootstrap y confirmar capacidades del plan/repositorio. Preferencia: PR obligatorio, una revisión, checks una vez exista workflow real, bloquear force push. Si no hay permisos/capacidades, explicar limitación; no hacer llamadas destructivas.

## Entrega al finalizar

Informar nombre, URL y SHA remoto, número y enlaces de issues, cuentas verificadas, invitaciones aceptadas vs pendientes, configuración real de ramas/CI y bloqueos. **No implementar componentes ni generar resultados de benchmark dentro de este bootstrap**.
