# Demostración y exposición (guion técnico previsto)

El paper asignado por el profesor es **https://hal.science/hal-04686419v1/document**. Al preparar este kit no se pudo verificar su contenido íntegro mediante una lectura fiable, por lo que **no se le atribuyen algoritmos, autores, resultados ni cifras**. Tras obtener PDF verificable, añadir referencia bibliográfica completa y una tabla de relación método-paper-implementación con páginas reales.

## Recorrido de demo (propuesta, sujeto a software terminado)

1. **Brickzon:** generar 100 000 registros con semilla y mostrar peso `.dat`, cabecera y `seek()` real a un registro variable.
2. **Poma:** `INDEX()` en 1 hilo y búsqueda por ID, SKU y fecha; mostrar encabezados y los 3 `.idx` escritos.
3. **Ángel:** ejecutar `INDEX()` con 4 workers, mostrar `tasks.queue`, estados PENDING/RUNNING/DONE y que la cola se integra al motor.
4. **Aldana:** marcar 20% como eliminados, ejecutar `PACK`, mostrar bytes liberados, nueva generación e índices coherentes, reinicio seguro.
5. **Marco:** comparar serial/paralelo (1, 2, 4, 8 hilos), equivalencia, CSV, speedup, eficiencia y explicar por qué el disco puede limitar la aceleración.

Cada integrante expone su aporte y evidencia; no narrar código que no existe. La referencia al artículo debe incorporar autores, título, año, método y páginas **solo tras lectura y verificación**.

## Preguntas previsibles

- ¿Por qué RAF? Acceso por offset de bytes sobre almacenamiento persistente; variable = leer longitud antes de avanzar.
- ¿Por qué no cargar todo a RAM? Es requisito out-of-core; índices, temporales y resultados permanecen en disco.
- ¿La cola paraleliza INDEX y PACK uno contra otro? No: paraleliza segmentos dentro de un job y serializa trabajos incompatibles.
- ¿Cómo prueban equivalencia? Comparación de IDs/resultados/bytes/índices entre versión serial y paralela.
- ¿Siempre mejora con más hilos? No; medir con HDD/SSD y reconocer contención de I/O.
- ¿Cómo se recupera una caída? Nueva generación solo se hace visible tras actualizar `CURRENT` de forma atómica; tareas RUNNING se pueden reprogramar.
