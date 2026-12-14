# TV Abuela

App muy sencilla para ver canales de TV gratuitos en un Fire TV Stick (Amazon) o Xiaomi TV Stick (Android TV).

- Arranca directamente en el último canal visto.
- **▲ / ▼** del mando cambian de canal, como en una tele de toda la vida.
- **OK** abre la lista de canales; **Atrás** la cierra.
- Letras grandes, número de canal siempre visible al cambiar.
- Si un canal no funciona, lo dice claro y se puede pasar al siguiente.

## Estructura

| Carpeta | Qué hay |
|---|---|
| `simulador/` | Versión web para probar en el PC antes de comprar el aparato |
| `herramientas/` | Script que genera `simulador/canales.json` desde la lista pública de iptv-org |
| `android/` | (pendiente) App Android TV / Fire TV que genera el APK |

## Probar el simulador

```powershell
python -m http.server 8765 --directory simulador
```

Abre http://localhost:8765 y usa el teclado (flechas, Intro, Esc, números) o el mando dibujado.

> En el navegador algunos canales no cargan porque sus servidores no permiten reproducirlos desde
> una web (CORS) o piden un User-Agent concreto. En la app Android eso no pasa.

## Cambiar los canales

Edita la lista `ORDEN` en `herramientas/generar_canales.py` y ejecuta:

```powershell
python herramientas/generar_canales.py
```

## Sobre los canales

Solo se usan emisiones **gratuitas y públicas** recopiladas por [iptv-org](https://github.com/iptv-org/iptv).
Canales como Telecinco, Cuatro o laSexta no emiten en abierto por internet; para esos hacen falta
sus apps oficiales (Mitele, Atresplayer) o una antena TDT. Los marcados como *Geo-blocked* solo
funcionan desde España.
