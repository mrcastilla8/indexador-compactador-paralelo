# Prompt único para Codex — crear repositorio y publicar el kit agent-first

Eres Codex operando en la terminal LOCAL autenticada de GitHub del propietario `mrcastilla8`. Tienes acceso a `git`, `gh` y al ZIP adjunto `KIT_AGENT_FIRST_INDEX_PACK.zip` o a su carpeta extraída `indexador-compactador-paralelo/`.

## Objetivo único de este primer encargo

**Crear y configurar `mrcastilla8/indexador-compactador-paralelo` como repositorio público; subir íntegramente los archivos del ZIP conservando rutas; invitar al mismo equipo del repositorio `mrcastilla8/expo-progra-paralela`; crear 12 issues de arranque y dejar trazabilidad verificable.** No desarrollar INDEX/PACK ni realizar benchmark ahora.

## Ejecución obligatoria

1. Inspecciona ZIP y `README.md`, `AGENTS.md`, `docs/00_INDICE.md`, `docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md`, `docs/05_PLAN_POR_INTEGRANTE.md`, `docs/12_BOOTSTRAP_GITHUB.md`. Comprueba que se conservaron los paths y que hay exactamente cinco agentes con sus archivos.
2. Ejecuta `gh auth status`, `gh api user --jq .login`, `git --version` y `gh --version`. Debe actuar `mrcastilla8`; si no, **NO crear ni invitar** desde otra cuenta.
3. Consulta el repositorio fuente con `gh api 'repos/mrcastilla8/expo-progra-paralela/commits?per_page=100' --jq '.[] | [.author.login, .commit.author.name] | @tsv'`. Verifica las cuatro cuentas: Poma `GabrielPGu`, Ángel `luisdem01`, Aldana `davidAC322`, y quinto colaborador `MarcosBasualdoAle`. Antes de invitar a esta última confirma que la correspondencia con **Brickzon** es correcta mediante datos verificables; si no puede confirmarse, deja esa invitación y sus asignaciones como BLOQUEADAS, sin sustituir por otro usuario. Marco `mrcastilla8` será propietario, no invitado.
4. Comprueba si `gh repo view mrcastilla8/indexador-compactador-paralelo` ya existe. Si existe y no es el bootstrap exacto que se pretende continuar, **no sobrescribir** y reportar conflicto. Si no existe, entra a la raíz del kit, inicia `git init -b main` (solo si falta), `git add .`, `git commit -m "docs: iniciar repositorio agent-first de INDEX y PACK"` y `gh repo create mrcastilla8/indexador-compactador-paralelo --public --source . --remote origin --push`. No usar `--private`; nunca crear dentro de expo-progra-paralela.
5. Verifica `gh repo view ... --json nameWithOwner,url,visibility,defaultBranchRef`, estado del `git remote -v`, `git rev-parse HEAD`, y existencia remota de `AGENTS.md`, `docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md`, `agents/*.md` y `issues/*.md`.
6. Para cada colaborador confirmado, ejecutar `gh api -X PUT repos/mrcastilla8/indexador-compactador-paralelo/collaborators/USUARIO -f permission=push`. Distinguir **invitación enviada** de **colaboración ya aceptada**. Verificar con `gh api repos/.../invitations` y, si procede, listado de colaboradores. No inventar éxito ni invitar usuarios diferentes. Si falla permiso/admin, reportar el código y continuar documentos/issues.
7. Crear etiquetas de módulo (`mod:storage`, `mod:index`, `mod:queue`, `mod:pack`, `mod:integracion`, `tipo:contrato`, `tipo:test`, `estado:bloqueado`) sin duplicados. Crear un issue por cada archivo `issues/I01_*.md` ... `issues/I12_*.md`. Títulos y cuerpos a partir de los propios archivos, conservando criterio de aceptación y dependencias. Asignar solo si la cuenta tiene acceso confirmado; si no, crear issue sin assignee y mantener propietario previsto mencionado en el cuerpo. Verificar `gh issue list` y obtener URLs.
8. Intentar configurar `main` contra pushes directos y con PR + al menos una revisión según las capacidades del repositorio/plan; no bloquear el setup por restricciones. Documentar exactamente lo aplicado y lo no disponible. No habilitar checks obligatorios que todavía no existan ni hacer force-push.
9. No modificar las decisiones binarias del documento técnico, no copiar código Java del profesor, no introducir Maven/Gradle ni dependencias externas en el bootstrap. La cola debe permanecer definida como **módulo interno** de INDEX/PACK y todo trabajo masivo debe ocurrir en disco por RAF. Un código funcional es tarea posterior de los cinco responsables.
10. Realiza una auditoría final de ruta/documentos, ramas, etiquetas, issues, invitaciones, permisos, commit inicial y repo real. Si hiciste algún cambio correctivo de documentación, commitéalo con mensaje en español, push y relee remoto. No cerrar issues como completados por haber creado el repo.

## Reporte final obligatorio

Tabla: `Paso | PASS/PARTIAL/BLOCKED | Evidencia verificable | Acción siguiente`. Incluir URL real, SHA, lista de archivos publicados, 12 links de issues, usernames exactos y estado real de invitación (enviada/aceptada/no enviada), estado protección `main`, y cualquier límite encontrado. **No decir que invitaste a Brickzon si solo inferiste su cuenta.**

No preguntes por decisiones ya fijadas; ejecuta la configuración disponible. Si falta permiso o identidad verificable para una acción sensible, no adivines y registra bloqueo específico sin detener el resto.
