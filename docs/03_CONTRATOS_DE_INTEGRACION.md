# Contratos mínimos de integración

Este documento fija los tipos compartidos y el intercambio básico entre módulos. Los bytes y offsets son los de [la especificación v1.0](01_ESPECIFICACION_TECNICA_INDEX_PACK.md). Las clases descritas aquí no implementan lectura, indexación, cola, compactación ni recuperación.

## Código y pruebas

Código fuente bajo `src/main/java/pe/unmsm/pcp/` y pruebas ejecutables sin dependencias bajo `src/test/java/pe/unmsm/pcp/`.

| Paquete | Responsable | Archivos de su dominio |
|---|---|---|
| `contracts` | Marco | Tipos compartidos y pruebas de esos tipos |
| `storage` | Brickzon | Códec `.dat`, acceso con `RandomAccessFile` y generador |
| `queue` | Ángel | Persistencia de `tasks.queue`, coordinación y workers |
| `index` | Poma | Índices `.idx`, ordenamiento externo y búsquedas |
| `pack`, `recovery` | Aldana | Compactación, generaciones, `CURRENT` y recuperación |
| `app`, `benchmark` | Marco, en la aplicación | CLI, integración y mediciones |

Cada integrante modifica su paquete y sus pruebas. Un cambio que afecte otro dominio se coordina mediante un PR de contrato.

## Clases compartidas

Todas están en `pe.unmsm.pcp.contracts` y contienen una sola instancia o descriptor, nunca colecciones de datos.

- `RegistroVenta` representa una línea con `ventaLineaId`, `fechaEpochMillis`, `cantidad`, `totalCentavos`, `sku`, `cliente` y `estado`.
- `RegistroLeido` contiene un `RegistroVenta`, su `offset` físico y `recordBytes`.
- `FormatoArchivo` contiene tamaños, límites y códigos establecidos para DAT, IDX y cola. No modifica ni codifica esos formatos.
- `Tarea` es el descriptor de cola: identificadores, tipo y estado, número de parte, rango de offsets, intento, contadores de salida y código de error. Los cuatro bytes reservados de la entrada permanecen cero al persistirla.

Los objetos usan nombres de campos del contrato y accesores `get...`. Los validadores de valores y la serialización pertenecen al módulo que lee o escribe el formato.

## Intercambio principal

Las siguientes entradas y salidas fijan responsabilidades, no obligan a crear una clase por operación.

| Operación | Recibe | Produce o devuelve | Responsable y dependencia |
|---|---|---|---|
| `IMPORTAR` | XLSX de Online Retail II, directorio e hilos | DAT generado fila por fila, mapa de origen e índices publicados | Marco usa CodecDat y la cola |
| Lectura/escritura DAT | RAF propio, offset o `RegistroVenta` | Cabecera, `RegistroLeido`, siguiente offset o escritura completada | Brickzon; expone a Poma y Aldana |
| `INDEX` | DAT, segmentos alineados y cantidad de trabajadores | Tres archivos IDX completos y ordenados | Poma lee con Brickzon; coordina tareas persistidas por Ángel |
| `BUSCAR_ID`, `BUSCAR_SKU`, `BUSCAR_FECHA` | Índices y clave o rango | Cero o más `RegistroLeido`, entregados uno a uno | Poma usa lectura de Brickzon |
| `ELIMINAR` | ID de venta activa | Estado cambiado en su byte del DAT y contador actualizado | Brickzon, bajo exclusión de mutaciones coordinada por Ángel |
| `PACK` | DAT y segmentos alineados | Partes de activos y nueva generación DAT más índices | Aldana usa lectura de Brickzon y reconstrucción de índices de Poma |
| Recuperar/publicar | Repositorio y archivos completos de una generación | Repositorio recuperado o `CURRENT` apuntando a generación validada | Aldana únicamente publica `CURRENT` |
| Ejecutar trabajo de cola | Tipo, rangos/partes y cantidad de trabajadores | `Tarea` persistida y estado final del trabajo | Ángel; handlers concretos de Poma y Aldana se integran después |
| CLI y benchmark | Comandos o copias equivalentes de entrada, operación, trabajadores y repeticiones | Código de salida/mensajes o mediciones y CSV | Marco, en issues posteriores |

Para búsquedas, Poma expone resultados registro a registro, de forma que el llamador no necesite mantener todas las coincidencias en memoria. `INDEX` y `PACK` publican solo artefactos completos según la especificación. Aldana es el único responsable de publicar `CURRENT`; Poma reconstruye índices, pero no los publica mediante el manifiesto.

## Compilación y prueba básica

Requiere JDK 21. Los comandos generan clases en `out/`, excluido de Git. Desde PowerShell, en la raíz del repositorio:

```powershell
New-Item -ItemType Directory -Force out | Out-Null
javac --release 21 -d out (Get-ChildItem -Recurse src/main/java -Filter *.java | ForEach-Object { $_.FullName })
javac --release 21 -cp out -d out (Get-ChildItem -Recurse src/test/java -Filter *.java | ForEach-Object { $_.FullName })
java -cp out pe.unmsm.pcp.contracts.PruebaContratos
```

En Linux/macOS:

```sh
mkdir -p out
javac --release 21 -d out $(find src/main/java -name '*.java')
javac --release 21 -cp out -d out $(find src/test/java -name '*.java')
java -cp out pe.unmsm.pcp.contracts.PruebaContratos
```

La prueba confirma construcción y lectura de los tipos compartidos y constantes de tamaño. La cobertura de integración se detalla en el README.
