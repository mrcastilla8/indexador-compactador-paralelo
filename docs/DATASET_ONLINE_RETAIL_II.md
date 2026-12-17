# Online Retail II

Daqing Chen (2019), [Online Retail II](https://archive.ics.uci.edu/dataset/502/online+retail+ii), UCI Machine Learning Repository, [DOI 10.24432/C5CG6D](https://doi.org/10.24432/C5CG6D). Licencia [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). El importador transforma el libro de transacciones de un comercio británico en líneas binarias filtradas. El Excel original se abre en modo lectura.

## Fuente verificada

El archivo `online_retail_II.xlsx` pesa 45 622 278 bytes. SHA-256 del original `bcbe73b35f5b7babf197fb0cb983a11f5d9ff929078d4aa53d171b1f2df2e980`. El benchmark verifica esa huella antes de aceptar el archivo. Una copia guardada de nuevo desde Excel puede tener otra huella.

| Hoja en orden de lectura | Filas sin encabezado | Aceptadas | Descartadas |
|---|---:|---:|---:|
| Year 2009-2010 | 525 461 | 407 675 | 117 786 |
| Year 2010-2011 | 541 910 | 397 913 | 143 997 |
| Ambas | 1 067 371 | 805 588 | 261 783 |

Se conserva cada observación incluso si las fechas se solapan o los campos coinciden. Los contadores representan líneas comerciales. Varias líneas pueden corresponder a una factura.

## Reglas de transformación

Las columnas son Invoice, StockCode, Description, Quantity, InvoiceDate, Price, Customer ID y Country. Se verifica la cabecera de cada hoja. Description y Country no tienen destino en DAT. Invoice permite detectar cancelaciones. Un ID positivo consecutivo se asigna por orden de aceptación y se conserva después de PACK. El mapa `origen-G.csv` enlaza ID, nombre de hoja y fila original, con G igual a la generación importada.

Se registra el primer motivo aplicable en este orden.

| Campo | Política | Rechazos |
|---|---|---:|
| Quantity | Entero positivo representable en int. Nunca invertir signos. | 22 950 |
| Invoice | Descartar facturas vacías o con prefijo C como otros. | 1 |
| Price | Precio no negativo. BigDecimal calcula Quantity × Price × 100 y redondea una vez con HALF_UP a peniques GBP en long. Se admite cero. | 5 |
| Customer ID | Descartar ausentes. | 238 795 |
| Customer ID | Conservar texto numérico positivo de hasta 255 dígitos, incluidos ceros iniciales. | 0 |
| StockCode | SKU literal de 1 a 32 caracteres ASCII del conjunto A-Z, 0-9 y guion. | 32 |
| InvoiceDate | Serial Excel válido, redondeado al milisegundo. | 0 |

Los registros nacen ACTIVO. El libro usa el calendario de 1900. El día 60 ficticio se rechaza, con bases 25568 antes y 25569 después. Para libros con date1904 la base es 24107. UTC es una convención de representación, sin inferir el huso original.

## Reproducción y límites

Usar IMPORTAR en un directorio nuevo y comparar `importacion-1.txt` antes de eliminar. El DAT inicial pesa 37 141 363 bytes y su SHA-256 es `a18e823307bc50e598fc9d21ede029eba18775cdc153a25a48acccd7e53fa1bf`. La cabecera contiene la generación, por lo que otra numeración cambia la huella. El informe cronometra la conversión y las huellas antes de INDEX.

ZipFile y StAX leen el perfil OOXML del original, con partes sheet1 y sheet2, referencias A-H y cadenas compartidas o inline. Se desactivan DTD y entidades externas. Los textos UTF-8 y su tabla de offsets residen en dos RAF temporales. El lector exige el diseño del libro, limita las celdas a 16 000 caracteres y aborta ante XML o referencias de cadenas ilegibles. No evalúa fórmulas ni convierte formatos de fecha localizados.
