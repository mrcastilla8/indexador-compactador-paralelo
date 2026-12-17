# Indexador y compactador paralelo de archivos

Proyecto de Programación Concurrente y Paralela de la FISI, UNMSM. Convierte las líneas comerciales de [Online Retail II de UCI](docs/DATASET_ONLINE_RETAIL_II.md) en registros variables, permite buscarlas mediante índices persistentes y recupera espacio después de bajas lógicas. La consola y las mediciones utilizan exclusivamente datos reales.

## Inicio rápido

Instala un JDK 21, descomprime el archivo oficial de UCI y ejecuta desde la raíz del repositorio. Se usa solo la biblioteca estándar. Reserva espacio para el libro, las generaciones anteriores, los índices y los temporales. Mantén un único proceso por repositorio.

### PowerShell

```powershell
New-Item -ItemType Directory -Force out/classes | Out-Null
javac --release 21 -Xlint:all -encoding UTF-8 -d out/classes (Get-ChildItem src -Recurse -Filter *.java).FullName
$x = Join-Path $HOME 'Downloads/online+retail+ii/online_retail_II.xlsx'
java -Xmx32m -cp out/classes pe.unmsm.pcp.app.Main --repo out/ventas IMPORTAR "$x" 4
java -Xmx32m -cp out/classes pe.unmsm.pcp.app.Main --repo out/ventas
```

### Linux

```sh
mkdir -p out/classes
find src -name '*.java' > out/fuentes.txt
javac --release 21 -Xlint:all -encoding UTF-8 -d out/classes @out/fuentes.txt
x="$HOME/Downloads/online+retail+ii/online_retail_II.xlsx"
java -Xmx32m -cp out/classes pe.unmsm.pcp.app.Main --repo out/ventas IMPORTAR "$x" 4
java -Xmx32m -cp out/classes pe.unmsm.pcp.app.Main --repo out/ventas
```

## Consola

Cada línea también puede pasarse como argumentos tras `--repo directorio`. Sin esa opción se usa `repositorio-ventas`. Las rutas con espacios van entre comillas dobles. La validación al abrir recorre los archivos y puede tardar varios minutos en el libro completo. Para consultas consecutivas conviene mantener abierta la consola.

| Comando | Efecto |
|---|---|
| `IMPORTAR "archivo.xlsx" [H]` | Crea DAT, mapa, informe y tres índices en un repositorio sin CURRENT. |
| `INDEX [H]` | Reconstruye los índices de los activos sobre el mismo DAT. |
| `BUSCAR_ID 1` | Muestra campos, importe en GBP y offset físico. |
| `BUSCAR_SKU 85048 5` | Cuenta coincidencias y muestra hasta cinco. Por defecto muestra 20. |
| `BUSCAR_FECHA 2009-12-01 2009-12-02 --limite 5` | Rango inclusivo. Un día sin fin cubre ese día. Un instante como `2009-12-01T07:45:00Z` busca esa marca exacta. |
| `ELIMINAR 1` | Cambia estado y contadores sin desplazar bytes. |
| `PACK [H]` | Publica un DAT compacto y tres índices nuevos. |
| `ESTADO` | Muestra generaciones, archivos, ocupación, bajas y tareas de la última cola. |
| `BENCHMARK "archivo.xlsx" out/serie1` | Genera una serie nueva en un directorio separado. |
| `AYUDA`, `SALIR` | Sintaxis y fin de sesión. |

H admite 1, 2, 4 u 8. El valor predeterminado es 4. El límite de consulta restringe la impresión y el total incluye todas las coincidencias activas.

## Arquitectura y responsabilidades

| Integrante | Aporte |
|---|---|
| Brickzon | Almacenamiento con RandomAccessFile, CodecDat, validación y bajas. El generador histórico queda disponible para pruebas previas. |
| Poma | Ordenamiento externo, índices por ID, fecha y SKU y búsquedas binarias. |
| Ángel | Cola persistente, partición, exclusión y trabajadores Thread con RAF propios. |
| Aldana | Partes de PACK, concatenación, validación, publicación atómica y recuperación. |
| Marco | Contratos, importación incremental, consola, integración, mediciones y certificación. |

[Arquitectura](docs/02_ARQUITECTURA_Y_MODULOS.md) · [Formato binario](docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md) · [Reglas del proyecto](AGENTS.md)

## Recuperación

Al abrir, Manifiesto valida CURRENT, DAT e índices y repara contadores de bajas interrumpidas. Las generaciones huérfanas se ignoran. Si falla una publicación, se conserva el manifiesto previo. Se retienen los archivos anteriores, por lo que el tamaño del DAT vigente y el espacio ocupado por el directorio son medidas distintas. La [política de cola](docs/04_CONCURRENCIA_Y_RECUPERACION.md) explica cuándo se reconstruye un trabajo.

## Pruebas y rendimiento

Con la variable `x` y las clases de arriba, estos comandos sirven en ambos entornos.

```sh
java -Xmx32m -cp out/classes pe.unmsm.pcp.integration.PruebaAplicacion "$x"
java -Xmx32m -cp out/classes pe.unmsm.pcp.integration.PruebaConsola "$x"
java -Xmx32m -cp out/classes pe.unmsm.pcp.integration.PruebaPlanExperimental
java -Xmx32m -cp out/classes pe.unmsm.pcp.app.Main --repo out/control BENCHMARK "$x" out/benchmark-v2
java -Xmx32m -cp out/classes pe.unmsm.pcp.integration.PruebaBenchmark out/benchmark-v2
```

Usa una carpeta de resultados nueva por ejecución y la misma ruta para la auditoría. El plan con semilla 20261216 separa 32 calentamientos de 96 mediciones oficiales y calcula 32 medianas. El benchmark completo puede tardar más de una hora. Consulta [pruebas](docs/07_PRUEBAS_Y_BENCHMARK.md), [metodología y resultados](docs/BENCHMARK_FINAL.md), [guion y artículo](docs/09_DEMO_Y_PAPER.md) y [evidencias](docs/11_CHECKLIST_Y_EVIDENCIAS.md).
