# Prácticas de programación del profesor — referencias originales

Estas seis copias de archivos Java provienen de la carpeta de Drive compartida para el curso. Se conservaron **byte por byte**, sin renombrar, reformatear ni corregir su contenido. Cada copia coincide con el SHA-256 registrado en Drive.

> **Distribución:** estas prácticas son material del curso. El acceso al Drive no acredita permiso de redistribución en un repositorio público. Antes de commitear estos archivos en GitHub, se debe confirmar autorización del profesor o titular. Si no existe autorización confirmada, utilizar las copias solo localmente, sin publicarlas, y mantener únicamente enlaces en el README del repositorio.

## Referencias por responsable

| Archivo | Uso sugerido | Responsable | Origen Drive |
|---|---|---|---|
| `DataIndex.java` | Acceso RandomAccessFile e indexación por posiciones; el código usa ordenamiento cuadrático y registros de ancho fijo. | Poma | [Archivo original](https://drive.google.com/file/d/1A89WcHV0GTRtXJvzY9YLaoMTxiMCrfiB/view) |
| `SynchronizedQueue.java` | Patrón productor/consumidor y solicitud/respuesta. Usa BlockingQueue y un trabajador: referencia conceptual, no implementación final. | Ángel | [Archivo original](https://drive.google.com/file/d/1bYWZInWSIRzP6ut1byCsZW-Xv9-psUSW/view) |
| `Create_RAF.java` | Conversión de texto a archivo de ancho fijo; útil para entender escritura física, no compatible sin cambios con registros variables. | Brickzon | [Archivo original](https://drive.google.com/file/d/1RlVTIju7nnrkPTnYOZlh1yuzK7WhOCDe/view) |
| `SO_Tools.java` | Ejemplos de seek/read y uso de RAF; algunas funciones silencian excepciones o dependen de tamaños fijos. | Brickzon y Aldana | [Archivo original](https://drive.google.com/file/d/1ZeWOKqRTRVRjUgrSO8-wSPgW0K0VUsHm/view) |
| `MultiThreading_UbiGeo_1.java` | Creación explícita de 25 hilos; no coordina correctamente sus finales, debe adaptarse. | Ángel | [Archivo original](https://drive.google.com/file/d/1IaG-StYvM-Oc15XXbkgip3ypxV80duPB/view) |
| `PP_Library.java` | Dependencia de ejemplos como DataIndex y SynchronizedQueue; utilidades de lectura, generación, arreglos y cálculo. | Poma y Ángel | [Archivo original](https://drive.google.com/file/d/1Q3L0-RSJ3UAZDiW-EgsxSVEE3oBBcGf1/view) |

## Reglas de reutilización

1. Los archivos son **material de lectura**, no módulos del producto. No trasladarlos a `src/main/java` ni a `src/test/java`. No incluirlos en el comando de `javac` del proyecto.
2. No ejecutar estas prácticas automáticamente: algunas requieren archivos de datos no incluidos o variables y rutas del entorno del profesor.
3. La implementación final respeta el contrato de `docs/01_ESPECIFICACION_TECNICA_INDEX_PACK.md`: datos e índices en disco con `RandomAccessFile`, registros variables, cola propia, `Thread`, memoria acotada y persistencia.
4. Reutilizar **ideas y métodos aplicables** con adaptación consciente. No copiar limitaciones o defectos (burbuja cuadrática, un solo worker, `BlockingQueue` donde se exige cola propia, esperas por `sleep`, cursores RAF compartidos, excepciones ignoradas).
5. En cada PR, indicar brevemente qué práctica se consultó y qué se adaptó; cuando se reproduzca un fragmento sustancial, comprobar licencia/permiso y atribuir según corresponda.
6. Para las dependencias pedagógicas: `PP_Library.java` aparece usado por `DataIndex.java` y `SynchronizedQueue.java`; `SO_Tools.java` es usado por `MultiThreading_UbiGeo_1.java`. No presuponga que las prácticas completas se ejecutan sin sus datasets.

## Fuentes y trazabilidad

- Carpeta del curso: https://drive.google.com/drive/folders/1uy_urHRqfSSstu8sEM5OIsKIfNmkY3wG
- Documento ya existente del proyecto: `docs/10_FUENTES_Y_REUTILIZACION.md`.
- Hashes de los originales: `MANIFIESTO_SHA256.md`.
