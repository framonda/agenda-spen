# Agenda con S Pen

Agenda para Android que se usa como una de papel: escribís con el S Pen en hojas rayadas color crema.

- **Agenda diaria**: una hoja por día. Cada renglón es una tarea; la hora se escribe en el margen.
- **Pendientes**: todo lo que falta hacer, y un buscador sobre todo lo escrito (la app lee tu letra con ML Kit, sin internet).
- **Libretas**: hojas por tema que quedan guardadas: lista para tildar (súper), cuenta con total, u hoja libre.
- **Avisos**: aviso previo configurable, aviso a la hora y resumen a la mañana que pregunta qué pendientes pasar a hoy.
- **Copia de seguridad**: un .zip que se mantiene actualizado solo en la carpeta de Google Drive que elijas.

## Gestos
| Qué | Cómo |
|---|---|
| Escribir | S Pen (el dedo no escribe, así podés apoyar la mano) |
| Hora | Escribirla en el margen, o tocar el margen para elegirla |
| Marcar hecha | Tachar con una raya |
| Borrar tinta | Botón lateral del S Pen apretado |
| Borrar tarea | Garabato encima, o mantener apretado con el dedo → Eliminar |
| Más opciones | Mantener apretado el renglón con el dedo |
| Cambiar de día | Deslizar con el dedo a los costados |

## Compilación
GitHub Actions compila el APK en cada push a `main` (pestaña *Actions* → artefacto). La clave de firma
está en el repo para que cada versión se instale encima de la anterior sin perder datos.
