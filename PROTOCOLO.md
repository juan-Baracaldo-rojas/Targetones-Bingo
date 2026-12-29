# Protocolo que debe cumplir la Balotera
WebSocket `ws://IP:PUERTO/`, JSON con campo `tipo`. NSD `_bingo._tcp`, atributo TXT `cupos` (ej. "4/12").
Un cartón es `{"id":"c1","numeros":[25 enteros por filas, centro 0]}`.

| tipo | campos |
|---|---|
| unirse (app) | codigo, nombre, dispositivo |
| aceptado | (ninguno) |
| rechazado | motivo: "codigo" o "llena" |
| elegir_tarjetas (app) | cantidad |
| tarjetas | cartones[] |
| ronda_iniciada | figura: linea, esquinas, L, X, T, lleno; premio; ronda |
| balota | letra, numero, orden |
| bingo (app) | ronda, carton |
| ganador | ganadores[{dispositivo,nombre,carton}], premio |
| estado | ronda, figura, premio, historial[] |
| ronda_anulada, mesa_cerrada | (ninguno) |

Al reconectar: responder `aceptado`, `tarjetas` y `estado`, sin contar al mismo `dispositivo` dos veces.
A quien entra con ronda en curso se le envían los mismos mensajes; la app espera la siguiente.
