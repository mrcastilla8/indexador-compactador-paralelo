# Mediciones sobre Online Retail II

Serie local del 16 de diciembre de 2026. Windows 11 Pro, Intel Core i5-12500H de 12 núcleos y 16 procesadores lógicos, SSD NVMe WD PC SN740 SDDPNQD-512G-1002, 8 000 364 KiB de memoria visible y 750 004 KiB libres al consultar Win32_OperatingSystem. Temurin 21.0.13.1+2-LTS, heap máximo de 33 554 432 bytes. Se consultaron Win32_Processor, Get-Partition, Get-Disk y Get-PhysicalDisk para identificar el equipo. La memoria libre es una observación puntual.

## Método y reproducción

Desde la raíz, compilar según el [README](../README.md) y usar la variable x con la ruta del [original verificado](DATASET_ONLINE_RETAIL_II.md). Elegir una salida nueva.

```sh
java -Xmx32m -cp out/classes pe.unmsm.pcp.app.Main --repo out/control BENCHMARK "$x" out/benchmark
java -Xmx32m -cp out/classes pe.unmsm.pcp.integration.PruebaBenchmark out/benchmark
```

1. Importar las dos hojas fuera del cronómetro. Tomar los primeros N IDs aceptados, materializar y publicar una base indexada por tamaño. Se ejecuta primero INDEX, después PACK.
2. Para PACK, marcar en lote privado cada quinto registro y sincronizar cabecera y datos antes de cronometrar. Hay 20 000, 50 000, 100 000 y 161 117 bajas respectivamente. La división entera deja tres líneas fuera del último grupo de cinco. La aplicación interactiva usa CodecDat.eliminar para cada baja individual.
3. Por operación y tamaño, ejecutar un calentamiento de un hilo y después tres repeticiones para cada H en orden 1, 2, 4, 8. System.nanoTime rodea Repositorio.ensayo. Incluye firma del DAT, cola, partición, trabajadores, fusión y controles internos. PACK incluye concatenación, comparación de activos y reconstrucción de los tres índices.
4. Se mide la preparación de archivos. Se excluyen importación, creación del repositorio base, bajas, auditoría posterior, publicación final y salida CSV. Cada corrida conserva CURRENT y el DAT de entrada. Se descartan exclusivamente los candidatos medidos después de compararlos. La demostración completa verifica aparte la publicación con Manifiesto.
5. Validar orden y cantidad, bajas, búsquedas de los IDs 1 y 5, SKU y fecha del primero, y comparar resultados y SHA-256 de DAT y tres índices contra el calentamiento. Los recuentos y una suma dependiente del orden de IDs y offsets aparecen en consultas. Se comprueba que la entrada conserve su SHA en cada repetición.

Se calcula T(H) como la mediana de las tres duraciones, S(H) = T(1) / T(H) y E(H) = S(H) / H. La tabla redondea a tres decimales. Los CSV guardan tiempos enteros en nanosegundos y seis decimales para las razones.

## INDEX

| Líneas | H | Mediana (s) | Aceleración | Eficiencia |
|---:|---:|---:|---:|---:|
| 100000 | 1 | 4.977 | 1.000 | 1.000 |
| 100000 | 2 | 2.862 | 1.739 | 0.870 |
| 100000 | 4 | 2.009 | 2.477 | 0.619 |
| 100000 | 8 | 2.666 | 1.867 | 0.233 |
| 250000 | 1 | 13.769 | 1.000 | 1.000 |
| 250000 | 2 | 7.537 | 1.827 | 0.913 |
| 250000 | 4 | 5.838 | 2.358 | 0.590 |
| 250000 | 8 | 5.769 | 2.387 | 0.298 |
| 500000 | 1 | 29.371 | 1.000 | 1.000 |
| 500000 | 2 | 13.534 | 2.170 | 1.085 |
| 500000 | 4 | 7.838 | 3.747 | 0.937 |
| 500000 | 8 | 6.378 | 4.605 | 0.576 |
| 805588 | 1 | 46.664 | 1.000 | 1.000 |
| 805588 | 2 | 22.413 | 2.082 | 1.041 |
| 805588 | 4 | 14.028 | 3.327 | 0.832 |
| 805588 | 8 | 12.083 | 3.862 | 0.483 |

## PACK

| Líneas | H | Mediana (s) | Aceleración | Eficiencia |
|---:|---:|---:|---:|---:|
| 100000 | 1 | 10.622 | 1.000 | 1.000 |
| 100000 | 2 | 8.893 | 1.194 | 0.597 |
| 100000 | 4 | 8.766 | 1.212 | 0.303 |
| 100000 | 8 | 9.050 | 1.174 | 0.147 |
| 250000 | 1 | 23.077 | 1.000 | 1.000 |
| 250000 | 2 | 20.621 | 1.119 | 0.560 |
| 250000 | 4 | 19.198 | 1.202 | 0.301 |
| 250000 | 8 | 20.317 | 1.136 | 0.142 |
| 500000 | 1 | 44.901 | 1.000 | 1.000 |
| 500000 | 2 | 41.746 | 1.076 | 0.538 |
| 500000 | 4 | 41.201 | 1.090 | 0.272 |
| 500000 | 8 | 41.337 | 1.086 | 0.136 |
| 805588 | 1 | 74.572 | 1.000 | 1.000 |
| 805588 | 2 | 61.945 | 1.204 | 0.602 |
| 805588 | 4 | 63.377 | 1.177 | 0.294 |
| 805588 | 8 | 64.452 | 1.157 | 0.145 |

## Interpretación y límites

En 805 588 líneas, INDEX pasó de 46,664 a 12,083 segundos con ocho hilos. Los tres índices ocuparon 70 891 840 bytes. Con 100 000 líneas, cuatro hilos superaron a ocho. El trabajo de coordinación y las esperas de disco pueden pesar más al disminuir el tamaño por segmento.

PACK mostró su menor mediana del conjunto completo con dos hilos, 61,945 segundos. Quedaron 644 471 registros y 29 713 009 bytes de DAT frente a 37 141 363 de entrada. La reconstrucción de índices desde un segmento y las comprobaciones posteriores al trabajo paralelo limitan la fracción acelerable. El tamaño de los índices compactados fue 56 713 544 bytes.

En dos escenarios INDEX con dos hilos, la razón S/H superó uno. Las medianas reflejan tiempos de pared, con cachés sin purgar, orden fijo y carga variable. La demostración completa y otras pruebas coincidieron con parte de las series de 100 000 y 250 000. No se aislaron frecuencia, caché ni saturación de E/S. Es una observación de este equipo con tres repeticiones, insuficiente para atribuir causalidad o declarar significativas las diferencias pequeñas.

## Evidencia local fuera de Git

PruebaBenchmark confirmó las 96 filas y 32 medianas, los tamaños, la equivalencia de huellas y las consultas. Los archivos de esta ejecución son identificables por SHA-256.

- `resultados.csv` — `97e55874778c81fb9fc60a8a2fed67358719ecd6c313336021576d367ce48698`
- `resumen.csv` — `71fb74891b0a9aa0f163af2107ba05b7f92f9ee1d415a4e431aa79ab5f1bfb86`

Los tiempos varían entre ejecuciones. Las huellas de los CSV identifican esta serie concreta.
