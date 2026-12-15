# Plan de pruebas y benchmark formal

## Matriz mínima

| Caso | Esperado |
|---|---|
| Crear 0, 1, 100 000 y 1 000 000 registros | Cabecera y tamaño físico íntegros; sin desbordes ni cargar dataset completo. |
| SKU 1 y 32 bytes ASCII / cliente UTF-8 1 y 255 bytes | Longitud de registro y avance exactos; rechazo de inválidos. |
| Búsqueda ID / SKU repetido / fecha intervalo | Coincidencias correctas, offsets a registros verdaderos y no devolver tombstones. |
| Eliminar 20% reproducible | Cambio de estado y contadores íntegros; sin borrar byte físicamente antes del PACK. |
| PACK | Recupera bytes, remueve tombstones, reconstruye los tres índices y conserva orden. |
| Hilos 1,2,4,8 | Resultados equivalentes; ningún segmento omitido o duplicado. |
| Interrupción antes de CURRENT | Sigue disponible generación anterior y se recuperan descriptores RUNNING. |
| EOF/truncado/índice corrupto | Mensaje claro y rechazo seguro; sin publicar resultados incorrectos. |
| Cierre limpio | `join`, archivos cerrados, cola sin workers colgados. |

## Benchmark honesto

- Ejecutar sobre **copias equivalentes** de datos para cada configuración, especialmente PACK (no comparar con dataset ya compactado).
- Anotar cantidad de registros, porcentaje eliminados, tamaño en bytes antes/después, SSD/HDD, CPU, RAM, SO y Java.
- Para `INDEX` y `PACK`, calentar JVM una vez fuera del intervalo medido; realizar al menos 3 repeticiones en igualdad de condiciones.
- `System.nanoTime()` como reloj monotónico. Reportar mediana y resultados de cada corrida, no un solo mejor caso.
- `T1`: tiempo serial de **igual algoritmo** usando 1 hilo; `Tp`: tiempo usando p hilos; `S(p)=T1/Tp`, `E(p)=S(p)/p`.
- Sin promesa de aceleración: I/O aleatorio y SSD/HDD pueden limitar o empeorar la ejecución paralela. Explicar resultados desfavorables.
- `INDEX` y `PACK` en tablas independientes; no mezclar tiempos de generación, validación o impresión con los del algoritmo a menos que todos estén declarados explícitamente.

## CSV propuesto

```csv
operacion,registros,porcentaje_eliminados,hilos,repeticion,tiempo_ns,bytes_entrada,bytes_salida,correcto
INDEX,100000,0,1,1,0,0,0,false
```

La fila anterior es **solo encabezado y ejemplo de estructura**, no un resultado experimental. Los valores reales los emite la aplicación; nunca commitear resultados inventados.

## Evidencias requeridas

- `java -version`, comandos, salida PASS de tests, tamaño en bytes de archivos generados y hash o checksum de resultados comparados.
- CSV y captura de tabla serial/paralela en ejecución real.
- Ensayo que fuerza interrupción y demuestra reanudación sin corrupción.
- Logs claros con ID de trabajo, segmento, hilo y estado; sin imprimir millón de registros por consola.
