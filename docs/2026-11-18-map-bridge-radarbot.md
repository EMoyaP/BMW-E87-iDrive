# Correcciones de la prueba real del 18/11/2026

Validación local: compilación release/debug y lint correctos; pruebas unitarias sin fallos. Reproducción GPS de 9,6 km en Android 11 correcta: consultas de límites, entrada en conducción y vuelta a reposo al detenerse. No es una medición de latencia sobre el hardware Jancar. La radio física y el transporte desde el Redmi en la red del coche requieren validación posterior.

## Mapa y posición

- La proyección visual sobre la carretera se conserva entre repintados. Solo se invalida al cambiar la posición, la vía seleccionada o la geometría.
- La ventana de geometría OSM permanece en memoria hasta desplazarse 300 m, transcurrir 60 s o terminar la importación inicial de semillas. Un resultado vacío conserva la ventana anterior solo si queda a menos de 500 m.
- Las cargas de mapa se agrupan: una activa y una posición pendiente, reemplazada por la más reciente. No se acumulan consultas antiguas ni se descartan todos los resultados por recibir otra posición.
- La búsqueda OSM del hilo principal se resuelve en un trabajador. La interfaz solo reutiliza resultados cercanos (40 m) y recientes (2 s circulando, 6 s parado). La validez no se amplía a resultados lejanos.
- La carga visual deja de llamar al matcher con estado; usa el contexto de conducción ya resuelto.
- Los logs incorporan número de vías, tiempo de consulta, antigüedad del fix y tiempo de entrega GPS. No se añaden coordenadas a esas métricas.

La cámara debe repintarse cuando el vehículo avanza. La precarga evita repetir lecturas y cálculos, no congela la imagen. No se precargan las cinco provincias completas en RAM.

## Bridge del Redmi

La prueba ADB anterior confirmó permiso de notificaciones, proceso activo y metadatos capturados. Las preferencias mostraban `Poll timed out` y ninguna IP de radio descubierta. No había medición de recepción exitosa en la radio: la ausencia de eventos antiguos no prueba ausencia de paquetes.

La versión 1.2 del companion enlaza UDP y HTTP a la red Wi-Fi disponible aunque no tenga Internet. Envía descubrimiento a broadcast global, broadcast de subred y puerta de enlace. Si UDP no responde, consulta `/health` de la puerta de enlace y exige la identidad `bmw-idrive`. No modifica la red predeterminada de otras apps.

iDrive registra descubrimiento, conexión y cambios de estado, muestra un aviso discreto al recibir el primer paquete y retira metadatos sin respuesta tras 20 s. Las peticiones de prueba no borran la canción. El endpoint HTTP se identifica y limita cabeceras/carga y concurrencia.

El Redmi recibió la actualización por ADB conservando datos. El enlace a través de la red del coche requiere otra prueba real; la radio estaba desconectada. El arnés local de Wi-Fi no recibió paquetes antes de desconectarse el móvil y no constituye una validación de transporte exitosa.

## Inspección estática de Radarbot 9.35.29

Se leyó la APK base instalada en el móvil, sin extraer su base de datos ni consultar endpoints privados. Se identificaron:

- Componentes HERE y definiciones de recursos HERE (cartografía y tráfico). Esto demuestra que están incluidos, no cuál usa cada pantalla en ejecución.
- Configuración remota con hosts `radarbot-db.s3.eu-west-1.amazonaws.com`, `radarbot-cdn.com`, `www.radarbotservices.com`, `realtime.radarbotservices.com` y `www.radarbot-osm.com`.
- No se identificó en esta revisión una atribución que asigne cada radar a un proveedor concreto. Los hosts identifican distribución, no el origen original de cada registro.
- El usuario confirmó que la pantalla de actualización indicaba base actualizada a 18/11/2026. ADB permitió leer la pantalla, pero Xiaomi rechazó la inyección de toques con `INJECT_EVENTS`.

Radarbot declara actualizaciones diarias con comunidad y proveedores:
https://help.radarbot.com/es/articles/13926708-por-que-faltan-radares-en-el-mapa

Los controles de policía se describen como reportes comunitarios:
https://help.radarbot.com/en/articles/14087773-why-am-i-not-receiving-police-alerts

Los términos identifican su catálogo como base propia:
https://www.radarbot.com/terminos-y-condiciones-de-uso/

Estos hallazgos no acreditan una API pública para importar el catálogo de Radarbot. iDrive mantiene sus fuentes independientes: DGT, OSM y el complemento estático empaquetado; TomTom aporta sus consultas configuradas.
