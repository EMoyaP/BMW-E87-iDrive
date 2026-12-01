# Prueba de sensores en la radio real — 20/11/2026

## Advertencia sobre el diagnóstico GNSS de esta unidad

Durante la prueba posterior del mapa, las consultas repetidas `dumpsys location` coincidieron con abortos del servicio GNSS del fabricante: `getDebugData_2_0: _hidl_cb not called, but must be called once`, dentro de `android.hardware.gnss@2.0-service`. Esa consulta de diagnóstico invoca la función defectuosa del HAL. Se detuvo el sondeo. No repetir `dumpsys location` ni `bugreport` que incluya ese dump para medir latencia en esta unidad: la propia medición puede causar la pérdida de GPS e invalidar la prueba. Usar callbacks estándar, logs ya emitidos y capturas. Los fallos observados bajo ese sondeo no acreditan que la pérdida fuera espontánea o causada por iDrive.

Radio RK3326, Android API 30, iDrive 2.0.29 (109), ADB Wi-Fi. Lectura pasiva: sin escrituras CAN/UART/MCU.

## Referencia física aportada por el usuario

- Conductor sentado; cinturón inicialmente desabrochado y posteriormente abrochado (confirmado expresamente).
- Cambio en P y freno de mano accionado. No se pidió cambiar estos mandos.
- Temperatura del conductor inicialmente 23 °C, pasajero 22,5 °C; ventilación en AUTO.
- Se corrigió la referencia inicial de puerta: estaba abierta; se cerró. Después volvió a abrirse, permaneció abierta durante la captura y se cerró al terminar.
- Se encendieron y apagaron las luces de cruce. La luz de cortesía interior se encendió con la puerta abierta.

## Evidencia

| Dato | Observación | Resultado |
|---|---|---|
| Sensores Android convencionales | `dumpsys sensorservice`: `No Sensors on the device` | No hay sensores registrados en esa interfaz; no equivale a ausencia de señales del coche |
| Climatización conductor | Al subir 23 → 24 °C, `frontRightTemp` cambió 23 → 23,5 → 24; `frontLeftTemp` siguió 22,5 | El campo OEM llamado right sigue el mando del conductor en esta configuración |
| Climatización pasajero | `frontLeftTemp=22,5` constante | Coincide con referencia, pendiente de cambio aislado del mando del pasajero |
| Ventilador | `frontWindLevel=2` mientras el usuario indica AUTO | Intensidad publicada; no se verificó el bit/modo AUTO |
| Luces detalladas CAN | Cruce/largas/freno (`CarLightStatus`) permanecen 0 con luces apagadas y encendidas | No interpretar estos ceros como estado físico confirmado |
| Aviso general de luces | `HandlerMainServer.onHeadLightChanged`: `[01 00 00 28]` a las 17:38:21; `[00 00 00 28]` a las 17:39:27 | Correlación encender/apagar confirmada en log OEM; no distingue posición/cruce/largas ni demuestra por sí sola que el getter de iDrive lo reciba |
| Puerta conductor | Vista JCRK01/CYA muestra Puertas=Cerradas también con puerta abierta y luz de cortesía encendida, edad de lectura ~1,2 s | Campo actual no validado; contradicción con estado real, no mero refresco antiguo |
| Freno de mano | Vista JCRK01/CYA muestra Liberado pese a referencia Accionado | Contradicción; no se probó una transición física |
| Cinturón / ocupación | No aparecen en la vista Jancar, ni se identificó transición OEM interpretable durante abrochado | No confirmados; no atribuir asiento ni ocupación |
| Marcha | Vista Jancar muestra marcha atrás inactiva | Solo coincide con P; no demuestra lectura de P ni del resto de marchas |
| GPS y gasolineras | Ubicación con precisión ~10 m y siete satélites; tarjeta termina mostrando precios | Descarga recuperada tras espera; no se ha demostrado fallo permanente de red |

## Alcance y próximos pasos

### Consulta directa del inspector 1.1

Se actualizó BMW Radio Inspector a 1.1 (2) y se ejecutó en la radio. La app conecta a `com.jancar.services/.car.CarService` con descriptor verificado y getters de lectura. Guarda una copia del informe en sus propios archivos para leerla por ADB con `run-as`, sin permisos sobre otras apps.

Con el cuadro indicando **80.606 km** según el usuario:

- `getTrip(0,0)` / `odometer_raw = -1`: kilometraje total no publicado por esta API en esta lectura.
- Autonomía, consumo, rpm, velocidad, batería, marcha y cinturón: `-1`.
- Temperatura exterior bruta `255`: no se valida como temperatura física.
- Puertas, luces y freno de mano: `0`; las pruebas anteriores contradicen puerta/freno y no acreditan detección dinámica para esos getters.
- Distancias/días de mantenimiento para índices 0 y 1: todos `0`; no se validan como plazo real ni como estado sin avisos.
- Versión CanBox: `H1H2BM030A-260120`.

Esto no demuestra que el coche no transmita el kilometraje en su CAN original; demuestra que el getter consultado en esta radio no entrega el dato. Informe local: `build/qa/sensors-20261120/inspector-live.json`.

Los logs OEM permiten observar señales que no necesariamente están disponibles en Binder para una app normal. No convertir coincidencias de log en soporte de API sin comprobar el contrato. En particular, no mostrar puertas cerradas o freno liberado como estados confirmados basándose solo en ceros predeterminados.

Evidencia local de esta sesión: `build/qa/sensors-20261120/` (logs, dumps y capturas; no se versiona). Los mensajes `avc denied` encontrados en HeadlightWorker incluyen `permissive=1`, por lo que no prueban un bloqueo efectivo de esas operaciones.
