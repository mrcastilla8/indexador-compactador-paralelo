# Fuentes revisadas y reutilización sin suponer funcionalidades no existentes

## Recursos del profesor — Drive compartido

- [Trabajo de aplicación: Indexación y Compactación](https://docs.google.com/document/d/1PnRzh_9iTyj4B6PmqWBXK7IkrgN3OtOZg1cgonbnG3Q/edit) — solicita INDEX y PACK sobre un repositorio tipo LSDFMS y procesamiento paralelo.
- [DataIndex.java](https://drive.google.com/file/d/1A89WcHV0GTRtXJvzY9YLaoMTxiMCrfiB/view) — lectura `RandomAccessFile`, ordenamiento de índices referenciando registros. Es un ejemplo sobre registros fijos; utiliza un ordenamiento cuadrático, no construye el producto persistente final requerido.
- [SynchronizedQueue.java](https://drive.google.com/file/d/1bYWZInWSIRzP6ut1byCsZW-Xv9-psUSW/view) — productor/consumidor con `BlockingQueue`, un trabajador. Inspiración conceptual; **no usar `BlockingQueue` en la implementación final** según las restricciones acordadas.
- [Create_RAF.java](https://drive.google.com/file/d/1RlVTIju7nnrkPTnYOZlh1yuzK7WhOCDe/view) — generación de registros de ancho fijo desde texto; no reutilizar su fórmula de offset para registros de tamaño variable.
- [SO_Tools.java](https://drive.google.com/file/d/1ZeWOKqRTRVRjUgrSO8-wSPgW0K0VUsHm/view) y [MultiThreading_UbiGeo_1.java](https://drive.google.com/file/d/1IaG-StYvM-Oc15XXbkgip3ypxV80duPB/view) — acceso por RAF y hilos explícitos, útiles como prácticas de estilo, no listas para copiar sin revisión.

## Proyecto anterior del mismo equipo

[expo-progra-paralela](https://github.com/mrcastilla8/expo-progra-paralela) — referencia de arquitectura out-of-core, apertura de un RAF por hilo, equivalencia, benchmarks reproducibles y consola. No copiar algoritmos de Pearson ni asumir que resuelven INDEX/PACK; reutilizar prácticas de ingeniería y criterios de pruebas, con atribución cuando corresponda.

## Artículo científico señalado

https://hal.science/hal-04686419v1/document

Estado: **PENDIENTE DE VERIFICACIÓN DEL PDF**. No completar referencia APA ni argumentar técnicas/resultados sin disponer del texto completo. Quien prepare la exposición deberá incorporar la referencia exacta y una relación trazable entre artículo y software.

## Buenas prácticas

El código de clase y el repositorio previo son fuentes de inspiración; conservar enlaces de procedencia, revisar permisos/licencias antes de copiar implementaciones y evitar insertar datos personales de estudiantes en los datasets de prueba.
