# INDEX y PACK con calentamiento por configuración

El 16 de diciembre de 2026 en Lima se ejecutaron 32 calentamientos y 96 mediciones oficiales. En las 805 588 líneas aceptadas de [Online Retail II](DATASET_ONLINE_RETAIL_II.md), INDEX obtuvo su menor mediana con ocho hilos (5,845 s) y PACK con cuatro (35,209 s). Las tablas contienen las tres mediciones en nanosegundos de cada configuración y las 32 medianas.

## Entorno y reproducción

Windows 11 Pro, Intel Core i5-12500H, 12 núcleos físicos y 16 procesadores lógicos. SSD NVMe WD PC SN740 SDDPNQD-512G-1002. Win32_OperatingSystem informó 8 000 364 KiB visibles y 711 820 KiB libres en la consulta previa. Temurin 21.0.13.1+2-LTS con heap máximo de 33 554 432 bytes. No se ejecutaron otras suites del proyecto durante esta serie. El sistema operativo permaneció compartido. El equipo se identificó con Win32_Processor, Get-Partition y Get-Disk.

La serie se ejecutó con el código de I11 en 139da14. Compilar desde la raíz según el [README](../README.md). La variable x apunta al XLSX original. El directorio debe estar libre. Para repetir en el mismo equipo cambiar el destino de los dos últimos comandos.

```sh
java -Xmx32m -cp out/classes pe.unmsm.pcp.integration.PruebaPlanExperimental
java -Xmx32m -cp out/classes pe.unmsm.pcp.app.Main --repo out/control BENCHMARK "$x" out/benchmark-v2
java -Xmx32m -cp out/classes pe.unmsm.pcp.integration.PruebaBenchmark out/benchmark-v2
```

## Protocolo

1. Verificar el SHA-256 del XLSX, importar ambas hojas y comprobar la huella del DAT y 805 588 aceptadas. Crear un prefijo de N registros en orden de ID para cada tamaño. Publicar su base privada una sola vez. Ejecutar INDEX y luego PACK. Para PACK marcar cada quinto ID y sincronizar antes del primer calentamiento. Las bajas son 20 000, 50 000, 100 000 y 161 117. La instantánea completa de PACK conserva 644 471 activos. Ningún ensayo compacta un resultado anterior.
2. PlanExperimental aplica Collections.shuffle a [1,2,4,8] con java.util.Random de semilla **20261216**. Sobre esas etiquetas se recorren los pasos [0,1,3,2], sumando el número de ronda, el índice de tamaño (0 a 3) y un desplazamiento de dos para PACK, módulo cuatro. Cada ronda recorre las cuatro configuraciones. La primera calienta cada H antes de registrar mediciones. Las tres siguientes se intercalan por ronda.
3. Los órdenes son A = 8→2→4→1, B = 2→1→8→4, C = 1→4→2→8 y D = 4→8→1→2. En las cuatro rondas, cada H ocupa cada posición una vez y cada par ordenado de hilos distintos aparece una vez como vecinos dentro de una ronda. Contando solo las tres oficiales y agregando los cuatro tamaños, cada H aparece tres veces en cada posición por operación.

| Líneas | INDEX, calentamiento y R1–R3 | PACK, calentamiento y R1–R3 |
|---:|---|---|
| 100 000 | A B C D | C D A B |
| 250 000 | B C D A | D A B C |
| 500 000 | C D A B | A B C D |
| 805 588 | D A B C | B C D A |

### Intervalo y controles

Dos lecturas de System.nanoTime rodean exclusivamente Repositorio.ensayo. Incluye exclusión, firma de entrada interna, metadatos, limpieza, cola, creación de hilos, partición, ejecución y cierre con join, fusión y controles internos. Incluye el mensaje de inicio de operación. PACK incluye concatenación, comparación de activos y reconstrucción de índices en un segmento. Se excluyen la preparación de la base, las bajas, los controles externos anteriores y posteriores, el borrado final de candidatos y la escritura CSV. Los candidatos medidos nunca se publican. La medición no representa la latencia completa de la consola.

Antes y después de cada turno se comprueba la huella de entrada. El candidato debe usar las generaciones previstas, conservar CURRENT y no dejar CURRENT.tmp. El grupo termina y comprueba errores fatales. Se reabre la cola y se exige que las H partes estén DONE, sin error, cubran el DAT contiguamente y sumen el número de activos. Se verifican contadores, orden, cardinalidad, consultas de ID 1 y 5, SKU y fecha del primer registro. La columna consultas recoge los dos conteos y una suma dependiente del orden de IDs y offsets.

En el primer calentamiento de cada combinación de tamaño y operación se recorre físicamente el DAT y se comprueban todos los offsets del primario y ambos secundarios frente al registro y la clave correspondientes. En los siguientes 15 turnos de ese escenario se exige identidad por SHA-256 de DAT y tres índices con esa referencia validada. La comprobación de offsets se transfiere así a archivos idénticos. Cada candidato se elimina antes de registrar éxito y el siguiente turno crea una cola nueva. El DAT importado y el XLSX se vuelven a verificar al terminar.

Los calentamientos van exclusivamente a calentamientos.csv. Se calcula T(H) como la mediana de R1, R2 y R3, S = T(1) / T(H) y E = S / H. El CSV conserva la mediana en nanosegundos. Δ expresa 100 × (T nueva / T histórica − 1), para la misma operación, tamaño e H. Un valor negativo representa menor tiempo. Las columnas de tiempos, S y E corresponden exclusivamente a la serie corregida.

## INDEX

| Líneas | H | R1 (ns) | R2 (ns) | R3 (ns) | Mediana (s) | S | E | Δ tiempo (%) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 100000 | 1 | 4379944600 | 5285221800 | 5190054600 | 5.190055 | 1.000000 | 1.000000 | 4.3 |
| 100000 | 2 | 2356793600 | 2615501900 | 2609198200 | 2.609198 | 1.989138 | 0.994569 | -8.8 |
| 100000 | 4 | 2154808000 | 1802019700 | 1816487200 | 1.816487 | 2.857193 | 0.714298 | -9.6 |
| 100000 | 8 | 2861195200 | 2798148100 | 2739294700 | 2.798148 | 1.854818 | 0.231852 | 5.0 |
| 250000 | 1 | 12493249600 | 14761203700 | 14078964500 | 14.078964 | 1.000000 | 1.000000 | 2.3 |
| 250000 | 2 | 6781628900 | 6807914100 | 6580405100 | 6.781629 | 2.076045 | 1.038022 | -10.0 |
| 250000 | 4 | 3843883000 | 3893060900 | 3913057900 | 3.893061 | 3.616425 | 0.904106 | -33.3 |
| 250000 | 8 | 3956303700 | 3777982200 | 3856100400 | 3.856100 | 3.651089 | 0.456386 | -33.2 |
| 500000 | 1 | 20994459900 | 20413687400 | 19734469300 | 20.413687 | 1.000000 | 1.000000 | -30.5 |
| 500000 | 2 | 10887342900 | 10870439500 | 11211117700 | 10.887343 | 1.874993 | 0.937496 | -19.6 |
| 500000 | 4 | 6418013500 | 5707102800 | 5556290100 | 5.707103 | 3.576891 | 0.894223 | -27.2 |
| 500000 | 8 | 4105468600 | 3908964600 | 3905183900 | 3.908965 | 5.222275 | 0.652784 | -38.7 |
| 805588 | 1 | 32464445600 | 31028875500 | 33410722300 | 32.464446 | 1.000000 | 1.000000 | -30.4 |
| 805588 | 2 | 17261713600 | 16832957400 | 17504554700 | 17.261714 | 1.880720 | 0.940360 | -23.0 |
| 805588 | 4 | 8815007100 | 8809868600 | 8750043000 | 8.809869 | 3.685009 | 0.921252 | -37.2 |
| 805588 | 8 | 5845311400 | 6400402200 | 5824884000 | 5.845311 | 5.553929 | 0.694241 | -51.6 |

## PACK

| Líneas | H | R1 (ns) | R2 (ns) | R3 (ns) | Mediana (s) | S | E | Δ tiempo (%) |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 100000 | 1 | 7652295100 | 9217006400 | 9418654200 | 9.217006 | 1.000000 | 1.000000 | -13.2 |
| 100000 | 2 | 8607690600 | 8427824400 | 8235634200 | 8.427824 | 1.093640 | 0.546820 | -5.2 |
| 100000 | 4 | 8188209900 | 8312329500 | 8456801700 | 8.312330 | 1.108836 | 0.277209 | -5.2 |
| 100000 | 8 | 8283046400 | 8350636600 | 8665529600 | 8.350637 | 1.103749 | 0.137969 | -7.7 |
| 250000 | 1 | 20481652600 | 11648944800 | 11455029000 | 11.648945 | 1.000000 | 1.000000 | -49.5 |
| 250000 | 2 | 19871226300 | 12982506400 | 10903703100 | 12.982506 | 0.897280 | 0.448640 | -37.0 |
| 250000 | 4 | 18414819000 | 10873696200 | 11736675500 | 11.736676 | 0.992525 | 0.248131 | -38.9 |
| 250000 | 8 | 21032741800 | 11499749300 | 11496253300 | 11.499749 | 1.012974 | 0.126622 | -43.4 |
| 500000 | 1 | 22907814300 | 24157205700 | 23358604400 | 23.358604 | 1.000000 | 1.000000 | -48.0 |
| 500000 | 2 | 22734546300 | 21714284500 | 21965163000 | 21.965163 | 1.063439 | 0.531719 | -47.4 |
| 500000 | 4 | 23253560700 | 21724472500 | 22008294300 | 22.008294 | 1.061355 | 0.265339 | -46.6 |
| 500000 | 8 | 22363135400 | 21506687000 | 22890118000 | 22.363135 | 1.044514 | 0.130564 | -45.9 |
| 805588 | 1 | 37618690800 | 36019382800 | 37171702500 | 37.171703 | 1.000000 | 1.000000 | -50.2 |
| 805588 | 2 | 36783377100 | 36784318100 | 35136138200 | 36.783377 | 1.010557 | 0.505279 | -40.6 |
| 805588 | 4 | 35710218800 | 34657915800 | 35209042500 | 35.209043 | 1.055743 | 0.263936 | -44.4 |
| 805588 | 8 | 36127600400 | 35775241800 | 35009841200 | 35.775242 | 1.039034 | 0.129879 | -44.5 |

## Interpretación

| Líneas | Menor mediana INDEX | Menor mediana PACK |
|---:|---:|---:|
| 100 000 | 4 hilos | 4 hilos |
| 250 000 | 8 hilos | 8 hilos |
| 500 000 | 8 hilos | 2 hilos |
| 805 588 | 8 hilos | 4 hilos |

En el tamaño completo, INDEX con ocho hilos tardó un 51,6 % menos que en la serie anterior con ocho. PACK con cuatro tardó un 44,4 % menos con respecto a cuatro en aquella serie. El mínimo observado para PACK pasó de dos a cuatro hilos. El DAT bajó de 37 141 363 a 29 713 009 bytes y los índices compactados ocuparon 56 713 544 bytes.

En INDEX con 250 000 líneas y dos hilos se observa E = 1,038022. Se conserva el cociente calculado. La caché, la frecuencia del procesador y la variabilidad de carga pueden afectar los tiempos de pared. En PACK con ese tamaño dos hilos tardaron más que uno. El procesamiento posterior a la fase paralela incluye trabajo secuencial. Las diferencias pequeñas, como los 43 ms entre dos y cuatro hilos de PACK con 500 000 líneas, requieren más repeticiones para evaluar su estabilidad.

Los tamaños y las operaciones siguen un orden fijo. Tres repeticiones por escenario no cubren las cuatro posiciones oficiales dentro de un único tamaño. No se vaciaron cachés, no se fijó la frecuencia del procesador y la primera serie coincidió parcialmente con otras pruebas. La rotación reduce el sesgo de posición. Estas observaciones no permiten atribuir los cambios exclusivamente al protocolo ni demostrar significación estadística.

## Evidencia local

El auditor leyó los 32 calentamientos y las 96 mediciones, verificó secuencia, formato, huellas, consultas, longitudes, errores y las 32 medianas con sus razones. Además, las 128 ejecuciones coincidieron en artefactos y consultas con la serie histórica. Las salidas se mantienen fuera de Git.

| Archivo en out/benchmark-v2 | SHA-256 |
|---|---|
| calentamientos.csv | `913e3001c8e41d670fc32fada15d5b9e5817298519ab940a0758755e6e84ef40` |
| resultados.csv | `a7f10ec5dc7b9dd3d4220461e71062230d98c60d5ad98b101d76a21f91e08844` |
| resumen.csv | `df36b4ec0a271ffd9456fcfe2fe36f302660c18e637ee54a1b491e04da3538bc` |

El archivo entorno.txt recoge tiempos UTC posteriores a la importación y datos del equipo. La serie histórica en out/benchmark conserva resultados.csv con SHA-256 `97e55874778c81fb9fc60a8a2fed67358719ecd6c313336021576d367ce48698` y resumen.csv con SHA-256 `71fb74891b0a9aa0f163af2107ba05b7f92f9ee1d415a4e431aa79ab5f1bfb86`.
