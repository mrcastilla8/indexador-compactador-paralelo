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
- Para cada operación y tamaño ejecutar una ronda de calentamiento que cubra H=1,2,4,8 y tres rondas oficiales intercaladas. Usar PlanExperimental con semilla 20261216. Las cuatro posiciones rotan y el calentamiento se registra en un archivo separado.
- PruebaPlanExperimental comprueba reproducibilidad, precedencia, ausencia de hilos duplicados por ronda y equilibrio de posiciones y pares. PruebaBenchmark verifica el orden en ambos CSV, las tres repeticiones por configuración, los resultados y las razones recalculadas. Ejecutar ambos como indica el README.
- El reloj cubre Repositorio.ensayo, incluida la cola, el cierre de trabajadores y la construcción de índices. La importación, la preparación de bajas, la auditoría externa y la escritura de resultados quedan fuera. Cada candidato se compara con la referencia de offsets verificada y se elimina sin sustituir CURRENT.
- `System.nanoTime()` como reloj monotónico. Reportar mediana y resultados de cada corrida, no un solo mejor caso.
- `T1`: tiempo serial de **igual algoritmo** usando 1 hilo; `Tp`: tiempo usando p hilos; `S(p)=T1/Tp`, `E(p)=S(p)/p`.
- Sin promesa de aceleración: I/O aleatorio y SSD/HDD pueden limitar o empeorar la ejecución paralela. Explicar resultados desfavorables.
- `INDEX` y `PACK` en tablas independientes; no mezclar tiempos de generación, validación o impresión con los del algoritmo a menos que todos estén declarados explícitamente.

## Pruebas ejecutables

Compilar como indica el [README](../README.md). Para las diez suites históricas en PowerShell se puede usar el siguiente recorrido. En este grupo se conserva el generador original para pruebas de regresión.

```powershell
Get-ChildItem src/test -Recurse -Filter Prueba*.java | Where-Object DirectoryName -NotMatch integration | ForEach-Object {
    java -Xmx32m -cp out/classes "pe.unmsm.pcp.$($_.Directory.Name).$($_.BaseName)"
    if ($LASTEXITCODE) { throw $_.Name }
}
```

En Linux, desde la raíz y con Bash.

```bash
for f in src/test/java/pe/unmsm/pcp/{contracts,index,pack,queue,recovery,storage}/Prueba*.java
do
    clase=${f#src/test/java/}
    clase=${clase%.java}
    java -Xmx32m -cp out/classes "${clase//\//.}" || exit 1
done
```

PruebaAplicacion comprueba la huella del DAT completo y los casos de corrupción y concurrencia sobre prefijos reales. PruebaConsola conserva 50 líneas originales por hoja y ejecuta el intérprete por entrada estándar. Ambas reciben el Excel original como único argumento. Para la serie experimental y los CSV, ver [benchmark](BENCHMARK_FINAL.md).

## Evidencias requeridas

- `java -version`, comandos, salida PASS de tests, tamaño en bytes de archivos generados y hash o checksum de resultados comparados.
- CSV y captura de tabla serial/paralela en ejecución real.
- Ensayo que fuerza interrupción y demuestra reanudación sin corrupción.
- Logs claros con ID de trabajo, segmento, hilo y estado; sin imprimir millón de registros por consola.
